package com.vectras.qemu.utils;

import android.net.LocalSocket;
import android.net.LocalSocketAddress;
import android.util.Log;

import com.vectras.qemu.Config;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.net.Socket;

public class QmpClient {

	private static final String TAG = "QmpClient";
	private static String requestCommandMode = "{ \"execute\": \"qmp_capabilities\" }";
	public static boolean allow_external = false;

	/**
	 * Returned whenever the command could not be delivered or its result could not be read
	 * (connect failure, EOF, timeout, malformed reply). It is shaped like a QMP error reply so
	 * every existing caller that parses "return"/"error" treats it as a failure; an empty string
	 * used to be returned instead and was then read as success.
	 */
	public static final String ERROR_RESPONSE =
			"{\"error\":{\"class\":\"QmpClientError\",\"desc\":\"QMP command failed: no response from QEMU\"}}";

	/** Greeting and capability negotiation answer immediately or not at all. */
	private static final int HANDSHAKE_TIMEOUT_MS = 5000;
	/**
	 * A human-monitor command such as savevm blocks until QEMU finishes it, so the command itself
	 * gets longer than the handshake. It is still a hard bound: a dead QEMU must not hang the
	 * caller, and hitting it is reported as {@link #ERROR_RESPONSE}, never as success.
	 */
	private static final int COMMAND_TIMEOUT_MS = 30000;

	public synchronized static String sendCommand(String command) {
		return sendCommand(command, null);
	}

	/**
	 * Sends a command to the QMP socket of one VM. The socket path is per VM, so naming the VM
	 * here is what keeps a command for a stopped/selected VM from landing on whichever VM the
	 * global {@link Config#vmID} currently points at. A null/empty vmId keeps the old behaviour
	 * of using {@link Config#vmID}.
	 */
	public synchronized static String sendCommand(String command, String vmId) {
		// Never null and never empty: callers parse the result as a QMP reply, and an empty
		// result used to be indistinguishable from a verified empty "return".
		String response = ERROR_RESPONSE;
		Socket pingSocket = null;
		LocalSocket localSocket = null;
		PrintWriter out = null;
		BufferedReader in = null;

		try {
		    if(allow_external) {
                pingSocket = new Socket(Config.QMPServer, Config.QMPPort);
                pingSocket.setSoTimeout(HANDSHAKE_TIMEOUT_MS);
                out = new PrintWriter(pingSocket.getOutputStream(), true);
                in = new BufferedReader(new InputStreamReader(pingSocket.getInputStream()));
		    } else {
		        localSocket = new LocalSocket();
		        String localQMPSocketPath = vmId != null && !vmId.trim().isEmpty()
						? Config.getLocalQMPSocketPath(vmId)
						: Config.getLocalQMPSocketPath();
                LocalSocketAddress localSocketAddr = new LocalSocketAddress(localQMPSocketPath, LocalSocketAddress.Namespace.FILESYSTEM);
                localSocket.connect(localSocketAddr);
                localSocket.setSoTimeout(HANDSHAKE_TIMEOUT_MS);
                out = new PrintWriter(localSocket.getOutputStream(), true);
                in = new BufferedReader(new InputStreamReader(localSocket.getInputStream()));
            }

			// QEMU greets first and refuses commands until qmp_capabilities succeeds. Consume
			// the greeting explicitly instead of letting it be mistaken for a command reply.
			if (readGreeting(in) == null) {
				Log.w(TAG, "No QMP greeting (EOF or timeout), command not sent.");
				return ERROR_RESPONSE;
			}

			sendRequest(out, QmpClient.requestCommandMode);
			if (out.checkError()) return ERROR_RESPONSE;
			String capabilities = readTerminalResponse(in);
			if (capabilities == null || !new JSONObject(capabilities).has("return")) {
				Log.w(TAG, "qmp_capabilities was not accepted: " + capabilities);
				return ERROR_RESPONSE;
			}

			if (pingSocket != null) pingSocket.setSoTimeout(COMMAND_TIMEOUT_MS);
			if (localSocket != null) localSocket.setSoTimeout(COMMAND_TIMEOUT_MS);

			sendRequest(out, command);
			if (out.checkError()) return ERROR_RESPONSE;
			String result = readTerminalResponse(in);
			if (result != null) response = result;
		} catch (java.net.ConnectException e) {
			Log.w(TAG, "Could not connect to QMP: " + e);
			if(Config.debugQmp)
			    e.printStackTrace();
		} catch(Exception e) {
            Log.e(TAG, "Error while connecting to QMP: " + e);
            if(Config.debugQmp)
				e.printStackTrace();
		} finally {
			if (out != null)
				out.close();
			try {
				if (in != null)
					in.close();
			} catch (IOException e) {
				e.printStackTrace();
			}
			// Both sockets have to be closed here. The local one was never closed at all, and the
			// TCP one was skipped whenever closing the reader threw, so every QMP call leaked a
			// file descriptor until the socket table ran out.
			try {
				if (pingSocket != null)
					pingSocket.close();
			} catch (IOException e) {
				e.printStackTrace();
			}
			try {
				if (localSocket != null)
					localSocket.close();
			} catch (IOException e) {
				e.printStackTrace();
			}

		}

		return response;
	}

	private static void sendRequest(PrintWriter out, String request) {

	    if(Config.debugQmp)
		    Log.i(TAG, "QMP request" + request);
		out.println(request);
	}

	/** Reads lines until the QMP greeting; null on EOF. Events before it are skipped. */
	private static String readGreeting(BufferedReader in) throws Exception {
		String line;
		while ((line = in.readLine()) != null) {
			if (Config.debugQmp)
				Log.i(TAG, "QMP greeting: " + line);
			JSONObject object = new JSONObject(line);
			if (object.has("QMP")) return line;
			// An error here means the handshake already failed; do not wait for more.
			if (object.has("error")) return null;
		}
		return null;
	}

	/**
	 * Reads lines until the reply that ends a command: an object with a "return" or an "error"
	 * key. Presence of the key is the test, not its string value: a successful reply is usually
	 * {@code {"return":{}}} or {@code {"return":""}}, and reading those with getString() threw,
	 * which used to burn the whole read timeout on every single command. Asynchronous events
	 * ({"event":...}) are skipped. Null means EOF before any terminal reply; a timeout throws.
	 */
	private static String readTerminalResponse(BufferedReader in) throws Exception {
		String line;
		while ((line = in.readLine()) != null) {
			if (Config.debugQmp)
				Log.i(TAG, "QMP response: " + line);
			JSONObject object = new JSONObject(line);
			if (object.has("return") || object.has("error")) return line;
		}
		return null;
	}

    private static String getResponse(BufferedReader in) throws Exception {
		String response = readTerminalResponse(in);
		return response == null ? ERROR_RESPONSE : response;
    }

	private static String getQueryMigrateResponse(BufferedReader in) throws Exception {
		String response = readTerminalResponse(in);
		return response == null ? ERROR_RESPONSE : response;
	}

	public static String migrate(boolean block, boolean inc, String uri) {

		// XXX: Detach should not be used via QMP according to docs
		// return "{\"execute\":\"migrate\",\"arguments\":{\"detach\":" + detach
		// + ",\"blk\":" + block + ",\"inc\":" + inc
		// + ",\"uri\":\"" + uri + "\"},\"id\":\"vectras\"}";

		// its better not to use block (full disk copy) cause its slow (though
		// safer)
		// see qmp-commands.hx for more info
		return "{\"execute\":\"migrate\",\"arguments\":{\"blk\":" + block + ",\"inc\":" + inc + ",\"uri\":\"" + uri
				+ "\"},\"id\":\"vectras\"}";

	}

    public static String changevncpasswd(String passwd) {

		return "{\"execute\": \"change\", \"arguments\": { \"device\": \"vnc\", \"target\": \"password\", \"arg\": \"" + passwd +"\" } }";

    }

    public static String ejectdev(String dev) {

        return "{ \"execute\": \"eject\", \"arguments\": { \"device\": \""+ dev +"\" } }";

    }

    public static String changedev(String dev, String value) {

        return "{ \"execute\": \"change\", \"arguments\": { \"device\": \""+dev+"\", \"target\": \"" + value + "\" } }";

    }



    public static String query_migrate() {
		return "{ \"execute\": \"query-migrate\" }";

	}

	public static String save_snapshot(String snapshot_name) {
		return "{\"execute\": \"snapshot-create\", \"arguments\": {\"name\": \""+ snapshot_name+"\"} }";

	}

	public static String query_snapshot() {
		return "{ \"execute\": \"query-snapshot-status\" }";

	}

	public static String stop() {
		return "{ \"execute\": \"stop\" }";

	}

	public static String cont() {
		return "{ \"execute\": \"cont\" }";

	}

	public static String powerDown() {
		return "{ \"execute\": \"system_powerdown\" }";

	}

	public static String reset() {
		return "{ \"execute\": \"system_reset\" }";

	}

	public static String getState() {
		return "{ \"execute\": \"query-status\" }";

	}
}
