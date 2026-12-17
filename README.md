# CS2SNS-ChatService
A multi-user secure chat service built in Java using socket programming, SSL/TLS encryption, and additional security controls.

## Setup

### 1. Install JDK 25

> **Use JDK 25**, the newest long-term support (LTS) release, not an older or non-LTS one.

Download JDK 25 from either:

- [Eclipse Temurin](https://adoptium.net/temurin/releases/?version=25): free OpenJDK builds from the Eclipse Foundation.
- [Oracle JDK](https://www.oracle.com/java/technologies/downloads/): Oracle's own build, free to use.

Put JDK 25 first on your `PATH` and check `java -version` shows 25.

**Why LTS matters:** Java releases a new version every six months, and one every two years is LTS.

| Release type | Security updates |
|---|---|
| Non-LTS (23, 24, 26, …) | About six months, until the next version comes out |
| LTS (17, 21, 25, …) | Several years. JDK 25 is supported until at least Sept 2031 ([Temurin](https://adoptium.net/support)) and Sept 2030 ([Oracle](https://www.oracle.com/java/technologies/java-se-support-roadmap.html)) |

Once support ends, any security bug found later stays unfixed. For example, JDK 23's support ended in January 2025, so it never received the fix for [CVE-2025-21587](https://ubuntu.com/security/CVE-2025-21587), a high-severity (CVSS 7.4) flaw in JSSE, the TLS library we use for Level 2.

### 2. Open in VS Code

1. Install the **Extension Pack for Java** (VS Code offers it when you open the folder).
2. Put source files in `src/`. Compiled classes go to `bin/`, which git ignores.
3. Open **Run and Debug** in the left sidebar and select a configuration from
   the dropdown. Click the green **▶** beside it or press **F5**.

### 3. Set up TLS (level 2)

Run commands from the project root. Choose one setup method.

#### Windows PowerShell with a generated password

For a new keystore, run this once. For a remote client, include the server's LAN IP
in the SAN list before generating the certificate, as described below.

```powershell
.\scripts\Invoke-WithKeystorePassword.ps1 -Generate -Command {
    keytool -genkeypair -alias chat-server -keyalg RSA -keysize 3072 -validity 365 -dname "CN=ChatServer" -ext "SAN=dns:localhost,ip:127.0.0.1" -keystore certs/server.p12 -storetype PKCS12 -storepass:env CHAT_KEYSTORE_PASSWORD
    if ($LASTEXITCODE -ne 0) { throw "Keystore creation failed" }
    keytool -exportcert -alias chat-server -keystore certs/server.p12 -rfc -file certs/server.crt -storepass:env CHAT_KEYSTORE_PASSWORD
    if ($LASTEXITCODE -ne 0) { throw "Certificate export failed" }
}
```

The script generates 32 random bytes, encodes them as Base64 and saves the password
using [Windows DPAPI](https://learn.microsoft.com/en-us/powershell/module/microsoft.powershell.security/convertfrom-securestring)
in `certs/keystore-password.dpapi`. Keep this file and the keystore private.
Use the same Windows account and computer to reopen it. If setup fails after the
password is saved, omit `-Generate` to reuse it and retry only the failed steps.

In VS Code, open **Run and Debug**, select **Server (TLS)** and click the green **▶**.
On Windows the server uses Windows PowerShell to unlock the saved password
automatically. An existing `CHAT_KEYSTORE_PASSWORD` value takes priority.
If the saved file is missing, the server prompts for a password. If it cannot
decrypt the file, check that you are using the original Windows account and computer.

Only run trusted commands inside the setup block. They and their child processes can read
`CHAT_KEYSTORE_PASSWORD`. The script restores the previous value when the block ends.

#### Manual setup with a password prompt

```
mkdir certs
keytool -genkeypair -alias chat-server -keyalg RSA -keysize 3072 -validity 365 -dname "CN=ChatServer" -ext "SAN=dns:localhost,ip:127.0.0.1" -keystore certs/server.p12 -storetype PKCS12
keytool -exportcert -alias chat-server -keystore certs/server.p12 -rfc -file certs/server.crt
```
For clients on another machine:

1. Add the server's IP to the SAN list, e.g. `-ext "SAN=dns:localhost,ip:127.0.0.1,ip:192.168.1.23"`.
2. Copy `certs/server.crt` into the client's `certs/` folder.
3. Do not share or commit `certs/server.p12`.

### 4. Starting the server with a manually chosen password

Run the server in an interactive terminal and enter the password when prompted.

```
java -cp bin chat.ChatServer --tls
```
In VS Code, select **Server (TLS)** in **Run and Debug**, start it and type
the password when prompted.

Do not put the password in `launch.json` or use `setx`.

## Level 4 — Chat between two computers

Open the same project version on both computers. Use a trusted network where
the devices can communicate. On Windows, run `ipconfig` on each computer
and note the IPv4 address of its connected Wi-Fi or Ethernet adapter.

1. Start **Server** and **Client** on the server computer. Join the chat.
2. On the second computer, open **Run and Debug** and select **Client (Remote)**.
   Click the green **▶** beside the dropdown or press **F5**. Enter
   the server's IPv4 address. The configuration supplies TCP port 6789.
   Join with a different name and exchange a test message in each direction.
3. If connecting fails, check the server address, network isolation and the
   [Windows Firewall settings](#windows-firewall-test) below.
4. Quit both clients and stop the plaintext server. Follow section 3 on the
   server, including its LAN IP in the certificate before generation.
   Transfer only the public `certs/server.crt` to the same path on the client.
5. In **Run and Debug**, start **Server (TLS)** on the server computer.
   Run **Client (TLS)** locally and **Client (Remote TLS)** on the second
   computer. Enter the same IP used in the certificate. Confirm both clients
   report TLS 1.3 and exchange messages again.

If TLS fails, compare the certificate fingerprint and IP entries on both
machines with `keytool -printcert -file certs/server.crt`. A changed server
IP may require a new certificate. Keep hostname verification enabled.

### Windows Firewall test

With the server running, test from the second computer in PowerShell.
Replace the example address with the server's LAN IPv4 address.

```powershell
Test-NetConnection -ComputerName 192.168.1.23 -Port 6789
```

Check `TcpTestSucceeded`. This command opens a TCP connection and closes it
without joining the chat. Use **Client (Remote TLS)** to verify the TLS
handshake and join with a username.

On the server, open `wf.msc` and select **Inbound Rules**. Match the full
`java.exe` path in the VS Code server terminal to the program in the rule
properties. Different Java installations can have identical rule names.
Record the original settings before changing anything. A broader allow rule
for the same executable can still permit traffic outside a narrower rule.

For our two-laptop test, we temporarily disabled the two broad TCP and UDP
exceptions for that Java runtime. We then used **New Rule → Custom** to
create a temporary inbound rule named `CS2SNS Chat Service - TCP 6789`.

| Setting | Value |
|---|---|
| Program | Full path to the server's Java executable |
| Protocol and ports | TCP, local port 6789, any remote port |
| Local address | Server laptop's Wi-Fi IPv4 address |
| Remote address | Second laptop's Wi-Fi IPv4 address |
| Action | Allow the connection |
| Profile | Only the active Wi-Fi profile, which was Public during our test |

| Firewall state | Result from the second laptop |
|---|---|
| Original Java exceptions enabled | TCP connection succeeded |
| Both exceptions disabled, server still listening | TCP connection failed |
| Temporary rule enabled, broad exceptions still disabled | TCP connection succeeded and the remote client joined using TLS 1.3 |

After testing, we removed the temporary rule and restored both original
exceptions. The restricted configuration was temporary. If repeating the
test, check the active profile with `Get-NetConnectionProfile` and confirm
both addresses and the Java path still match before enabling a rule.

## Level 5 — Compare plaintext and TLS traffic in Wireshark

Run the server and both clients on one Windows computer. Install
[Wireshark](https://www.wireshark.org/download.html) with Npcap and complete
the Level 2 TLS setup for `localhost`. Use test messages only. Save captures
and screenshots outside the repository because the plaintext capture contains
the conversation.

### Capture the same conversation twice

| Run | VS Code server | VS Code client (launch twice) | Capture file |
|---|---|---|---|
| Plaintext | **Server** | **Client** | `01-plaintext.pcapng` |
| TLS | **Server (TLS)** | **Client (TLS)** | `02-tls.pcapng` |

Follow these steps once for each row, starting with plaintext.

1. In Wireshark, select **Adapter for loopback traffic capture**. Set the
   **capture filter** to `tcp port 6789` and start a fresh capture before
   launching the clients so the handshake is included.
2. In VS Code, use **Run and Debug** to start the server and two clients
   from the same row above. Join as Rayyan and Muhammad. For the TLS run,
   check that both clients report TLS 1.3.
3. Once both users have joined, send `This is a confidential message for CS2SNS.`
   as Rayyan. Reply with `I have received your confidential message.` as
   Muhammad. Confirm both clients display both messages.
4. Enter `/quit` in each client. Stop the capture, save it under the filename
   above and stop the server to free port 6789.

### Compare the captures

- **Plaintext** — Open `01-plaintext.pcapng`. Right-click a packet carrying
  chat data and choose **Follow → TCP Stream**. Select **ASCII** and capture
  a screenshot showing both usernames and the readable messages.
- **TLS** — Open `02-tls.pcapng` and use the **display filter** `tls`.
  Select a TLS 1.3 **Application Data** packet from the message exchange.
  Expand **Transport Layer Security** and the record layer, then select
  **Encrypted Application Data**. Capture the packet list, expanded details
  and highlighted bytes in one screenshot. Frame 69 was an example in our
  capture. Frame numbers vary between runs.

In our test, **Follow → TCP Stream** showed both messages in plaintext.
With TLS 1.3, neither username nor either message was readable in the
captured stream without session keys. The loopback IP addresses, TCP ports,
packet sizes and timing remained visible.
