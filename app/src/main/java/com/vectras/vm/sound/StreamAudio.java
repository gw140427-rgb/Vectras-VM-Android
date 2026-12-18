package com.vectras.vm.sound;

import android.app.Activity;
import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;
import android.util.Log;

import com.vectras.vm.utils.FileUtils;

import java.io.RandomAccessFile;

public class StreamAudio {
    private final String TAG = "StreamAudio";
    private Context context;
    private boolean isPlay;
    private String filePath = "";
    private int sampleRate = 48000;
    public boolean isDestroyed;
    private StreamAudio cross;
    AudioTrack audioTrack;
    private SoundEffect soundEffect;

    public StreamAudio(Context context) {
        this.context = context;
    }

    public boolean isPlaying() {
        return isPlay;
    }

    public void stop() {
        isPlay = false;

        AudioTrack track = audioTrack;
        audioTrack = null;

        if (track == null) return;

        try {
            // stop() throws IllegalStateException when the track was never started (the file was
            // still missing, or the player failed), which used to crash the VM screen.
            if (track.getState() == AudioTrack.STATE_INITIALIZED) track.stop();
        } catch (Exception e) {
            Log.d(TAG, "stop: " + e.getMessage());
        }

        try {
            track.release();
        } catch (Exception e) {
            Log.d(TAG, "release: " + e.getMessage());
        }
    }

    public void play() {
        if (filePath == null || filePath.isEmpty()) return;
        if (context == null) {
            Log.d(TAG, "play: no context, audio stays off.");
            return;
        }
        streamFromFile();
    }

    public void setFile(String path) {
        filePath = path;
    }

    public String getFile() {
        return filePath;
    }

    public void setCross(StreamAudio streamAudio) {
        cross = streamAudio;
    }

    public void setMinimumSampleRate() {
        sampleRate = 44100;
    }

    public void setHighSampleRate() {
        sampleRate = 48000;
    }

    float volume = 1f;

    public void setVolume(float volume) {
        this.volume = volume / 100;
        if (audioTrack != null) audioTrack.setVolume(this.volume);
    }

    float nextPlayVolume = -1;

    public void setNextPlayVolume(float volume) {
        this.volume = volume / 100;
    }

    public float getVolume() {
        return volume * 100;
    }


    public void release() {
        isPlay = false;
        releaseSoundEffect();
    }

    public void streamFromFile() {
        if (isPlay) return;

        isPlay = true;

        new Thread(() -> {
            Log.d(TAG, "Play: " + filePath);

            while (isPlay && !FileUtils.isFileExists(filePath)) {
                try {
                    Thread.sleep(500);
                } catch (InterruptedException e) {
                    isPlay = false;
                    Log.d(TAG, "Failed to wait for: " + filePath);
                    return;
                }
            }

            if (!isPlay) return;

            Log.d(TAG, "Preparing to play: " + filePath);

            int minBuf = AudioTrack.getMinBufferSize(sampleRate,
                    AudioFormat.CHANNEL_OUT_STEREO,
                    AudioFormat.ENCODING_PCM_16BIT);

            if (minBuf <= 0) {
                isPlay = false;
                Log.d(TAG, "Failed to get min buffer size");
                return;
            }

            AudioTrack track;

            try {
                track = new AudioTrack.Builder()
                        .setAudioAttributes(new AudioAttributes.Builder()
                                .setUsage(AudioAttributes.USAGE_MEDIA)
                                .build())
                        .setAudioFormat(new AudioFormat.Builder()
                                .setSampleRate(sampleRate)
                                .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                                .build())
                        .setBufferSizeInBytes(minBuf * 4)
                        .setTransferMode(AudioTrack.MODE_STREAM)
                        .build();
            } catch (Exception e) {
                // A device can refuse a new AudioTrack (no output, too many tracks); keep quiet
                // instead of crashing the VM screen.
                Log.e(TAG, "Failed to create AudioTrack: " + e.getMessage());
                isPlay = false;
                return;
            }

            audioTrack = track;

            try {
                track.setVolume(nextPlayVolume < 0 ? volume : nextPlayVolume);
                nextPlayVolume = -1;
                applyEffect(track);
                track.play();
            } catch (Exception e) {
                Log.e(TAG, "Failed to start playback: " + e.getMessage());
                stop();
                return;
            }

            if (cross != null && !cross.isDestroyed && cross.isPlaying()) cross.stop();

            try (RandomAccessFile raf = new RandomAccessFile(filePath, "r")) {
                byte[] buffer = new byte[minBuf];
                long lastPos = raf.length();

                Log.d(TAG, "Playing: " + filePath);

                while (isPlay && !isContextDestroyed(context)) {
                    long fileSize = raf.length();

                    if (fileSize > lastPos) {
                        raf.seek(lastPos);
                        int bytesRead = raf.read(buffer);
                        if (bytesRead > 0) {
                            track.write(buffer, 0, bytesRead);
                            lastPos += bytesRead;
                        }
                    } else {
                        // Bound the physical size of the WAV stream: once playback has
                        // caught up past 64MB, truncate the consumed part away. QEMU
                        // keeps writing at its own offset, so the next samples land
                        // after a sparse hole and this reader (which keeps lastPos)
                        // reads only the new audio; the hole costs no disk blocks.
                        // Without this the file grows ~691MB per hour of guest audio.
                        if (lastPos > 64L * 1024 * 1024 && fileSize - lastPos < minBuf) {
                            try (RandomAccessFile trunc = new RandomAccessFile(filePath, "rw")) {
                                if (trunc.length() - lastPos < minBuf) {
                                    trunc.setLength(0);
                                    Log.d(TAG, "Truncated consumed audio at " + lastPos);
                                }
                            } catch (Exception e) {
                                Log.d(TAG, "audio truncate failed: " + e.getMessage());
                            }
                        }
                        Thread.sleep(10);
                    }
                }
            } catch (Exception e) {
                isPlay = false;
                Log.e(TAG, e.getMessage());
            } finally {
                // Release the track on every exit path; a released track is silent, a leaked one
                // keeps the audio device busy for the next VM.
                stop();
            }

            if (cross != null && !cross.isDestroyed && !cross.isPlaying()) cross.play();
        }).start();
    }

    float[] currentdBData = new float[5];

    public void applyEffect(AudioTrack audioTrack) {
        if (audioTrack == null || context == null) return;
        // The Equalizer can be missing on a device without the effect, and it can be released
        // between two calls; reading through it crashed the playback thread.
        if (soundEffect != null && (soundEffect.equalizer == null || soundEffect.equalizer.getNumberOfBands() < 2))
            return;

        AudioSettingsData audioSettingsData = new AudioSettingsData(context);

        if (!audioSettingsData.isEqualizerEnabled()) {
            releaseSoundEffect();
            return;
        }

        try {
            if (soundEffect == null || soundEffect.session != audioTrack.getAudioSessionId())
                soundEffect = new SoundEffect(context, audioTrack.getAudioSessionId());
        } catch (Exception e) {
            Log.d(TAG, "applyEffect: equalizer is not available: " + e.getMessage());
            releaseSoundEffect();
            return;
        }

        if (soundEffect.equalizer == null || soundEffect.equalizer.getNumberOfBands() < 2) return;

        float[] dBData = new float[5];

        //Bass -> Mid -> Treble
        dBData[0] = audioSettingsData.getLowBass();
        dBData[1] = audioSettingsData.getBass();
        dBData[2] = audioSettingsData.getMid();
        dBData[3] = audioSettingsData.getTreble();
        dBData[4] = audioSettingsData.getUpperTreble();

        if (
                currentdBData[0] == dBData[0] &&
                        currentdBData[1] == dBData[1] &&
                        currentdBData[2] == dBData[2] &&
                        currentdBData[3] == dBData[3] &&
                        currentdBData[4] == dBData[4]) {
            return;
        }

        this.currentdBData = dBData;

        // Convert dB to mB
        for (int i = 0; i < dBData.length; i++) {
            dBData[i] = dBData[i] * 100;
        }

        soundEffect.applyEffect(dBData);

        soundEffect.setEnabled(audioSettingsData.isEqualizerEnabled());

        Log.d(TAG, "Equalizer enabled: " + audioSettingsData.isEqualizerEnabled());
    }

    public void releaseSoundEffect() {
        if (soundEffect != null) {
            soundEffect.setEnabled(false);
            soundEffect.release();
            soundEffect = null;
        }
    }

    private boolean isContextDestroyed(Context context) {
        if (context instanceof Activity activity) {
            isDestroyed = activity.isDestroyed() || activity.isFinishing();
            return isDestroyed;
        }
        return false;
    }
}
