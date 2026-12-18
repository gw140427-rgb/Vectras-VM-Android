package com.vectras.vm.manager;

import android.content.Context;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;

import com.vectras.vm.R;
import com.vectras.vm.utils.ClipboardUltils;
import com.vectras.vm.utils.DialogUtils;
import com.vectras.vm.utils.FileUtils;
import com.vectras.vm.utils.ProgressDialog;
import com.vectras.vterm.Terminal2;

import java.io.File;

/**
 * A tiny HTTP server the guest can reach at 10.0.2.2 to exchange files with the host.
 *
 * It serves a dedicated folder, not the whole Downloads directory, and it can be stopped from
 * the same dialog that starts it; before, Downloads stayed exposed on the port until the app
 * process died. The server also accepts PUT, which is what the advertised
 * {@code curl -T} upload command needs: python's stock http.server answers it with 501.
 */
public class HostSharedFolder {
    public static final String TAG = "HostSharedFolder";
    public static final String MAIN_URL = "http://10.0.2.2:19000";
    public static final String EX_UPLOAD_COMMAND = "curl -T myfile.txt http://10.0.2.2:19000/myfile.txt";
    /** Dedicated exchange folder inside Downloads, so the rest of Downloads is not exposed. */
    public static final String SHARED_DIR = new File(
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
            "NeoVM-Shared").getAbsolutePath();

    private static final String SERVER_SCRIPT = "neovm_shared_server.py";
    private static final int PORT = 19000;

    /**
     * Minimal file server: GET/HEAD from SimpleHTTPRequestHandler plus PUT uploads confined to
     * the served directory. Written into the app files dir, never into the shared folder itself.
     */
    private static final String SERVER_SOURCE = String.join("\n",
            "import os",
            "import sys",
            "import tempfile",
            "from http.server import SimpleHTTPRequestHandler, ThreadingHTTPServer",
            "from urllib.parse import unquote, urlparse",
            "",
            "ROOT = os.path.realpath(sys.argv[2])",
            "",
            "class Handler(SimpleHTTPRequestHandler):",
            "    def __init__(self, *args, **kwargs):",
            "        super().__init__(*args, directory=ROOT, **kwargs)",
            "",
            "    def do_PUT(self):",
            "        rel = unquote(urlparse(self.path).path).lstrip('/')",
            "        dest = os.path.realpath(os.path.join(ROOT, rel))",
            "        if not rel or os.path.commonpath([ROOT, dest]) != ROOT:",
            "            self.send_error(403)",
            "            return",
            "        if os.path.isdir(dest):",
            "            self.send_error(409)",
            "            return",
            "        length = self.headers.get('Content-Length')",
            "        if length is None:",
            "            self.send_error(411)",
            "            return",
            "        try:",
            "            length = int(length)",
            "        except ValueError:",
            "            self.send_error(400)",
            "            return",
            "        if length < 0:",
            "            self.send_error(400)",
            "            return",
            "        if length > 512*1024*1024:",
            "            self.send_error(413)",
            "            return",
            "        os.makedirs(os.path.dirname(dest), exist_ok=True)",
            "        # The upload lands in its own staging file and is only swapped in once every",
            "        # advertised byte arrived: writing the target directly left a truncated",
            "        # (or half-replaced) file behind when the guest went away mid-upload, and",
            "        # the answer still said 201. Two uploads of the same name must not share a",
            "        # staging file, so it is created unique instead of derived from dest.",
            "        try:",
            "            fd, part = tempfile.mkstemp(dir=os.path.dirname(dest), prefix='.neovm-upload-')",
            "        except OSError:",
            "            self.send_error(500)",
            "            return",
            "        remaining = length",
            "        complete = False",
            "        try:",
            "            with os.fdopen(fd, 'wb') as out:",
            "                while remaining > 0:",
            "                    chunk = self.rfile.read(min(65536, remaining))",
            "                    if not chunk:",
            "                        break",
            "                    out.write(chunk)",
            "                    remaining -= len(chunk)",
            "            if remaining == 0:",
            "                os.chmod(part, 0o644)",
            "                os.replace(part, dest)",
            "                complete = True",
            "        except OSError:",
            "            complete = False",
            "        if not complete:",
            "            try:",
            "                os.remove(part)",
            "            except OSError:",
            "                pass",
            "            try:",
            "                self.send_error(400, 'incomplete upload')",
            "            except OSError:",
            "                pass",
            "            return",
            "        self.send_response(201)",
            "        self.send_header('Content-Length', '0')",
            "        self.end_headers()",
            "",
            "ThreadingHTTPServer(('127.0.0.1', int(sys.argv[1])), Handler).serve_forever()",
            "");

    private static String shellQuote(String value) {
        return "'" + value.replace("'", "'\\''") + "'";
    }

    private static boolean isRunning(Terminal2 terminal2) {
        return !terminal2.executeOnThisThread("pgrep -f " + shellQuote(SERVER_SCRIPT)).trim().isEmpty();
    }

    /** Stops the shared-folder server (including one started by an older build). */
    public static void stop(Context context) {
        new Thread(() -> {
            Terminal2 terminal2 = new Terminal2(context);
            terminal2.executeOnThisThread("pkill -f " + shellQuote(SERVER_SCRIPT) + " 2>/dev/null");
            // Builds before this one ran a bare http.server on the same port with no stop path.
            terminal2.executeOnThisThread("pkill -f 'http.server " + PORT + "' 2>/dev/null");
        }).start();
    }

    public static void start(Context context) {
        ProgressDialog progressDialog = new ProgressDialog(context);
        progressDialog.setText(context.getString(R.string.just_a_moment));
        progressDialog.setFixTextColor(true);
        progressDialog.show();

        new Thread(() -> {
            boolean isRuning;

            Terminal2 terminal2 = new Terminal2(context);

            if (!isRunning(terminal2)) {
                // An older build's server would still hold the port and expose Downloads.
                terminal2.executeOnThisThread("pkill -f 'http.server " + PORT + "' 2>/dev/null");

                if (!terminal2.executeOnThisThread("which python3").contains("python3"))
                    terminal2.executeOnThisThread("apk add python3");

                File sharedDir = new File(SHARED_DIR);
                if (!sharedDir.isDirectory() && !sharedDir.mkdirs()) {
                    terminal2.executeOnThisThread("mkdir -p " + shellQuote(SHARED_DIR));
                }

                File script = new File(context.getFilesDir(), SERVER_SCRIPT);
                // Atomic: a half-written server script must never be the one python runs.
                FileUtils.atomicWrite(script,
                        SERVER_SOURCE.getBytes(java.nio.charset.StandardCharsets.UTF_8));

                new Terminal2(context).execute("python3 " + shellQuote(script.getAbsolutePath())
                        + " " + PORT + " " + shellQuote(SHARED_DIR));

                isRuning = !terminal2.executeOnThisThread(
                        "sleep 1; pgrep -f " + shellQuote(SERVER_SCRIPT)).trim().isEmpty();
            } else {
                isRuning = true;
            }

            new Handler(Looper.getMainLooper()).post(() -> {
                progressDialog.reset();

                if (isRuning) {
                    DialogUtils.threeDialog(
                            context,
                            context.getString(R.string.the_server_is_running),
                            String.format(context.getString(R.string.host_shared_folder_format_content), MAIN_URL, EX_UPLOAD_COMMAND),
                            context.getString(R.string.copy_link),
                            context.getString(R.string.copy_upload_command),
                            context.getString(R.string.stop),
                            true,
                            R.drawable.folder_24px,
                            true,
                            () -> ClipboardUltils.copyToClipboard(context, MAIN_URL),
                            () -> ClipboardUltils.copyToClipboard(context, EX_UPLOAD_COMMAND),
                            () -> {
                                stop(context);
                                Toast.makeText(context, R.string.done, Toast.LENGTH_SHORT).show();
                            },
                            null
                    );
                } else {
                    DialogUtils.oopsDialog(context, context.getString(R.string.host_shared_folder_error_content));
                }
            });
        }).start();
    }
}
