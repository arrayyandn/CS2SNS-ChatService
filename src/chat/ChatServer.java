package chat;

import java.io.Console;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.List;
import java.util.Scanner;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArraySet;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLServerSocket;


/**
 * Hosts the group chat: accepts client connections and broadcasts each
 * message to every connected user.
 *
 * <p>Usage: {@code ChatServer [port] [--tls]}, where port is 1-65535.
 */
public class ChatServer {

    static final int DEFAULT_PORT = 6789;

    static final String TLS_VERSION = "TLSv1.3";
    static final String KEYSTORE_FILE = "certs/server.p12";
    static final String PASSWORD_ENV = "CHAT_KEYSTORE_PASSWORD";

    static final String NAME_ACCEPTED = "NAMEOK ";
    static final String NAME_REJECTED = "NAMEBAD ";
    static final String MSG = "MSG ";
    static final String QUIT = "/quit";
    static final int MAX_NAME_LENGTH = 20;
    static final int MAX_MESSAGE_LENGTH = 500;
    static final int JOIN_TIMEOUT_MS = 30_000;
    static final int MAX_CONNECTIONS = 20;

    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm:ss");

    private final Set<ClientHandler> members = new CopyOnWriteArraySet<>();
    private final AtomicInteger connections = new AtomicInteger();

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
                if (connections.incrementAndGet() > MAX_CONNECTIONS) {
                    connections.decrementAndGet();
                    log("Refused " + socket.getRemoteSocketAddress() + ": server full");
                    socket.close();
                    continue;
                }
                log("Connection from " + socket.getRemoteSocketAddress());
                new Thread(new ClientHandler(socket, this)).start();
            }
        }
    }

    private ServerSocket openServerSocket() throws IOException {
        if (!tls) {
            return new ServerSocket(port);
        }

        char[] password = keystorePassword();

        try (InputStream in = new FileInputStream(KEYSTORE_FILE)) {
            KeyStore keyStore = KeyStore.getInstance("PKCS12");
            keyStore.load(in, password);

            KeyManagerFactory kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
            kmf.init(keyStore, password);

            SSLContext context = SSLContext.getInstance(TLS_VERSION);
            context.init(kmf.getKeyManagers(), null, null);

            SSLServerSocket server = (SSLServerSocket) context.getServerSocketFactory().createServerSocket(port);
            server.setEnabledProtocols(new String[] {TLS_VERSION});
            return server;

        } catch (GeneralSecurityException e) {
            throw new IOException("TLS setup failed: " + e.getMessage(), e);

        } finally {
            Arrays.fill(password, '\0');
        }
    }


    @SuppressWarnings("resource")
    private static char[] keystorePassword() throws IOException {
        String fromEnv = System.getenv(PASSWORD_ENV);
        if (fromEnv != null && !fromEnv.isEmpty()) {
            return fromEnv.toCharArray();
        }

        Path saved = Path.of("certs", "keystore-password.dpapi");
        if (System.getProperty("os.name").startsWith("Windows") && Files.isRegularFile(saved)) {
            return readWindowsPassword(saved);
        }

        Console console = System.console();
        if (console != null) {
            char[] typed = console.readPassword("Keystore password: ");
            if (typed != null) {
                return typed;
            }
        }

        System.out.print("Keystore password: ");
        Scanner scanner = new Scanner(System.in);
        return scanner.hasNextLine() ? scanner.nextLine().toCharArray() : new char[0];
    }

    // Windows PowerShell decrypts the saved DPAPI value under the current account.
    // Its output goes only to this process through a private pipe.
    private static char[] readWindowsPassword(Path saved) throws IOException {
        Path powershell = Path.of(System.getenv("SystemRoot"), "System32", "WindowsPowerShell",
                "v1.0", "powershell.exe");
        // Avoid loading incompatible PowerShell 7 modules from an inherited module path.
        String command = "$ErrorActionPreference = 'Stop'; "
                + "Import-Module ($PSHOME + '\\Modules\\Microsoft.PowerShell.Security\\Microsoft.PowerShell.Security.psd1'); "
                + "$secret = ConvertTo-SecureString ([Console]::ReadLine()); "
                + "try { [Console]::Write([Net.NetworkCredential]::new('', $secret).Password) } "
                + "finally { $secret.Dispose() }";
        ProcessBuilder builder = new ProcessBuilder(powershell.toString(), "-NoProfile", "-NonInteractive",
                "-Command", command);
        Process helper = builder.redirectInput(saved.toFile())
                .redirectError(ProcessBuilder.Redirect.DISCARD).start();
        try (InputStream output = helper.getInputStream()) {
            if (!helper.waitFor(10, TimeUnit.SECONDS) || helper.exitValue() != 0) {
                throw new IOException("Cannot unlock the saved password. Use the Windows account "
                        + "and computer that created it.");
            }
            // The setup script generates 32 random bytes encoded as 44 ASCII characters.
            byte[] bytes = output.readNBytes(45);
            try {
                if (bytes.length != 44) {
                    throw new IOException("Unexpected saved password format.");
                }
                char[] password = new char[bytes.length];
                for (int i = 0; i < bytes.length; i++) {
                    password[i] = (char) bytes[i];
                }
                return password;
            } finally {
                Arrays.fill(bytes, (byte) 0);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Password retrieval interrupted.", e);
        } finally {
            helper.destroyForcibly();
        }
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

    void connectionClosed() {
        connections.decrementAndGet();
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
