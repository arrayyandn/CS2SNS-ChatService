package chat;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;

import javax.net.ssl.SSLException;
import javax.net.ssl.SSLSession;
import javax.net.ssl.SSLSocket;

/**
 * Server-side handler for one connected user, run on its own thread.
 * Reads the user's chosen name, then passes each message they send to the
 * server for broadcasting, and removes them from the chat when they leave.
 */
public class ClientHandler implements Runnable {

    private final Socket socket;
    private final ChatServer server;
    private PrintWriter out;
    private String username = "";

    public ClientHandler(Socket socket, ChatServer server) {
        this.socket = socket;
        this.server = server;
    }

    String getUsername() {
        return username;
    }

    synchronized void send(String line) {
        if (out != null) {
            out.println(line);
        }
    }

    @Override
    public void run() {
        boolean joined = false;
        try (socket;
             BufferedReader in = new BufferedReader(
                     new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
             PrintWriter writer = new PrintWriter(socket.getOutputStream(), true, StandardCharsets.UTF_8)) {

            socket.setSoTimeout(ChatServer.JOIN_TIMEOUT_MS);

            if (socket instanceof SSLSocket secure) {
                secure.startHandshake();
                SSLSession session = secure.getSession();
                ChatServer.log("TLS handshake with " + socket.getRemoteSocketAddress() + ": "
                        + session.getProtocol() + ", " + session.getCipherSuite());
            }

            synchronized (this) {
                out = writer;
            }

            joined = chooseName(in);
            if (!joined) {
                return;
            }

            socket.setSoTimeout(0);

            String line;
            while ((line = readLine(in)) != null) {
                if (line.equalsIgnoreCase(ChatServer.QUIT)) {
                    break;
                }
                if (!line.isBlank()) {
                    server.post(this, line);
                }
            }
        } catch (SSLException e) {
            ChatServer.log("TLS failed with " + socket.getRemoteSocketAddress() + ": " + e.getMessage());
        } catch (SocketTimeoutException e) {
            ChatServer.log(socket.getRemoteSocketAddress() + " took too long to join");
        } catch (IOException e) {
            ChatServer.log("Lost connection to " + socket.getRemoteSocketAddress() + ": " + e.getMessage());
        } finally {
            server.connectionClosed();
            if (joined) {
                server.leave(this);
            } else {
                ChatServer.log("Connection from " + socket.getRemoteSocketAddress() + " closed before joining");
            }
        }
    }

    private boolean chooseName(BufferedReader in) throws IOException {
        String name;
        while ((name = readLine(in)) != null) {
            name = name.trim();
            String problem = ChatServer.checkName(name);
            if (problem != null) {
                send(ChatServer.NAME_REJECTED + problem);
                continue;
            }
            username = name;
            if (server.join(this)) {
                return true;
            }
            username = "";
            send(ChatServer.NAME_REJECTED + "'" + name + "' is already in the chat");
        }
        return false;
    }

    /** Reads one line, but gives up if it's longer than MAX_MESSAGE_LENGTH,
     * so one client can't fill the server's memory.
     */
    private static String readLine(BufferedReader in) throws IOException {
        StringBuilder line = new StringBuilder();
        int c;

        while ((c = in.read()) != -1) {
            if (c == '\n') {
                return line.toString();
            }
            if (c == '\r') {
                continue;
            }
            if (line.length() >= ChatServer.MAX_MESSAGE_LENGTH) {
                throw new IOException("message longer than " + ChatServer.MAX_MESSAGE_LENGTH + " characters");
            }
            line.append((char) c);
        }
        return line.isEmpty() ? null : line.toString();
    }
}
