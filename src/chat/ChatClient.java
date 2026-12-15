package chat;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;


/**
 * Command-line chat client: connects to a ChatServer, sends what the user types
 * and prints messages from everyone else. Type /quit to leave.
 *
 * <p>Usage: {@code ChatClient [host] [port] [--tls]}
 */
public class ChatClient {

    private static volatile boolean userQuit = false;

    public static void main(String[] args) {
        boolean tls = Arrays.asList(args).contains("--tls");
        List<String> rest = Arrays.stream(args).filter(a -> !a.equals("--tls")).toList();
        String host = rest.isEmpty() ? "localhost" : rest.get(0);
        int port;

        try {
            port = rest.size() > 1 ? ChatServer.parsePort(rest.get(1)) : ChatServer.DEFAULT_PORT;
        } catch (IllegalArgumentException e) {
            System.err.println(e.getMessage());
            System.err.println("Usage: ChatClient [host] [port] [--tls]");
            return;
        }
        System.out.println("Connecting to " + host + ":" + port + (tls ? " (TLS)" : " (plaintext)"));

        BufferedReader keyboard = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8));

        Socket socket;
        try {
            socket = openSocket(host, port, tls);
        } catch (IOException e) {
            System.out.println("Could not connect: " + e.getMessage());
            return;
        }

        try (
            socket; 
            BufferedReader in = new BufferedReader(
                new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8)
            );
            PrintWriter out = new PrintWriter(socket.getOutputStream(), true, StandardCharsets.UTF_8)
        ) {

            if (!join(keyboard, in, out)) {
                return;
            }
            System.out.println("Type a message and press Enter. Type " + ChatServer.QUIT + " to leave.");

            Thread receiver = new Thread(() -> receive(in));
            receiver.setDaemon(true);
            receiver.start();

            String line;
            while ((line = keyboard.readLine()) != null) {
                if (line.equalsIgnoreCase(ChatServer.QUIT)) {
                    userQuit = true;
                }
                out.println(line);
                if (userQuit) {
                    break;
                }
            }
        } catch (IOException e) {
            System.out.println("Connection Lost: " + e.getMessage());
        }  
    }

    private static Socket openSocket(String host, int port, boolean tls) throws IOException {
        if (tls) {
            throw new UnsupportedOperationException("TLS is Level 2 and not implemented yet");
        }
        return new Socket(host, port);
    }

    private static boolean join(BufferedReader keyboard, BufferedReader in, PrintWriter out) throws IOException {
        while (true) {
            System.out.print("Username: ");
            String name = keyboard.readLine();
            if (name == null) {
                return false;
            }
            out.println(name);

            String reply;
            do {
                reply = in.readLine();
                if (reply == null) {
                    System.out.println("Server closed the connection.");
                    return false;
                }
            } while (!reply.startsWith(ChatServer.NAME_ACCEPTED) && !reply.startsWith(ChatServer.NAME_REJECTED));

            if (reply.startsWith(ChatServer.NAME_ACCEPTED)) {
                System.out.println("Joined the chat as " + reply.substring(ChatServer.NAME_ACCEPTED.length()));
                return true;
            }
            System.out.println("Name not accepted: " + reply.substring(ChatServer.NAME_REJECTED.length()));
        }
    }

    private static void receive(BufferedReader in) {
        try {
            String line;
            while ((line = in.readLine()) != null) {
                if (line.startsWith(ChatServer.MSG)) {
                    System.out.println(line.substring(ChatServer.MSG.length()));
                }
            }
        } catch (IOException e) {
            // Socket closed: either the user quit or a server
            // stopped or dropped the connection.
        }
        if (!userQuit) {
            System.out.println("Disconnected from server.");
        }
        System.exit(0);
    }
}
