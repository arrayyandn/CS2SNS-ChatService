package chat;

import java.io.IOException;
import java.net.ServerSocket;
import java.net.Socket;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArraySet;


/**
 * Hosts the group chat: accepts client connections and broadcasts each
 * message to every connected user.
 *
 * <p>Usage: {@code ChatServer [port] [--tls]}, where port is 1-65535.
 */
public class ChatServer {

    static final int DEFAULT_PORT = 6789;

    static final String NAME_ACCEPTED = "NAMEOK ";
    static final String NAME_REJECTED = "NAMEBAD ";
    static final String MSG = "MSG ";
    static final String QUIT = "/quit";
    static final int MAX_NAME_LENGTH = 20;

    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm:ss");

    private final Set<ClientHandler> members = new CopyOnWriteArraySet<>();

    private final int port;
    private final boolean tls;

    public ChatServer(int port, boolean tls) {
        this.port = port;
        this.tls = tls;
    }

    public static void main(String[] args) {
        boolean tls = Arrays.asList(args).contains("--tls");
        List<String> rest = Arrays.stream(args).filter(a -> !a.equals("--tls")).toList();

        int port;
        try {
            port = rest.isEmpty() ? DEFAULT_PORT : parsePort(rest.get(0));
        } catch (IllegalArgumentException e) {
            System.err.println(e.getMessage());
            System.err.println("Usage: ChatServer [port] [--tls]");
            return;
        }
        try {
            new ChatServer(port, tls).start();
        } catch (IOException e) {
            System.err.println("Server stopped: " + e.getMessage());
        }
    }

    public void start() throws IOException {
        try (ServerSocket server = openServerSocket()) {
            log("Server on port " + port + (tls ? " (TLS)" : " (plaintext)") + ", waiting for users");
            while (true) {
                Socket socket = server.accept();
                log("Connection from " + socket.getRemoteSocketAddress());
                new Thread(new ClientHandler(socket, this)).start();
            }
        }
    }

    private ServerSocket openServerSocket() throws IOException {
        if (tls) {
            throw new UnsupportedOperationException("TLS is Level 2 and not implemented yet");
        }
        return new ServerSocket(port);
    }


    static int parsePort(String text) {
        try {
            int port = Integer.parseInt(text);
            if (port >= 1 && port <= 65535) {
                return port;
            }
        } catch (NumberFormatException e) { 
            // Handled by the throw below.
        }
        // Not a number or outside the range of 1-65535 (valid port values).
        throw new IllegalArgumentException("Invalid port: " + text);
    }

    static String checkName(String name) {
        if (name.isEmpty()) {
            return "name can't be empty";
        }
        if (name.length() > MAX_NAME_LENGTH) {
            return "name must be at most " + MAX_NAME_LENGTH + " characters";
        }
        if (!name.matches("[A-Za-z0-9_-]+")) {
            return "use only letters, digits, _ or -";
        }
        return null;
    }

    synchronized boolean join(ClientHandler user) {
        for (ClientHandler m : members) {
            if (m.getUsername().equalsIgnoreCase(user.getUsername())) {
                return false;
            }
        }
        members.add(user);
        user.send(NAME_ACCEPTED + user.getUsername());
        log(user.getUsername() + " joined (" + members.size() + " online)");
        broadcast("* " + user.getUsername() + " joined the chat");
        return true;
    }

    void leave(ClientHandler user) {
        if (members.remove(user)) {
            log(user.getUsername() + " left (" + members.size() + " online)");
            broadcast("* " + user.getUsername() + " left the chat");
        }
    }

    void post(ClientHandler sender, String text) {
        broadcast(sender.getUsername() + ": " + text);
    }

    private void broadcast(String line) {
        String stamped = "[" + LocalTime.now().format(TIME) + "] " + line;
        for (ClientHandler m : members) {
            m.send(MSG + stamped);
        }
    }

    static void log(String message) {
        System.out.println("[" + LocalTime.now().format(TIME) + "] " + message);
    }
}
