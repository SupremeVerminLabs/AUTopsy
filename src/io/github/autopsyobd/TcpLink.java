package io.github.autopsyobd;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;

/** Wi-Fi adapters: plain TCP, usually 192.168.0.10:35000 on the adapter's own network. */
final class TcpLink {
    private TcpLink() {
    }

    static Link open(ConnectHelp.HostPort hp, StringBuilder log) throws IOException {
        log.append("Wi-Fi ").append(hp).append(": ");
        Socket s = new Socket();
        try {
            s.connect(new InetSocketAddress(hp.host, hp.port), 8000);
        } catch (IOException e) {
            log.append("failed: ").append(e.getMessage()).append('\n');
            try {
                s.close();
            } catch (IOException ignored) {
            }
            throw new IOException("Wi-Fi connection to " + hp + " failed: " + e.getMessage()
                + ". Is the tablet joined to the adapter's Wi-Fi network?");
        }
        log.append("connected\n");
        return new StreamLink(s.getInputStream(), s.getOutputStream(), s);
    }
}
