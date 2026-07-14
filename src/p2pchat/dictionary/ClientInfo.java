package p2pchat.dictionary;

import java.io.PrintWriter;

public class ClientInfo {

    private String clientId;

    private String clientName;

    private String clientIp;

    private int clientPort;

    private long lastAliveTime;

    private PrintWriter writer;

    public ClientInfo(
            String clientId,
            String clientName,
            String clientIp,
            int clientPort,
            long lastAliveTime,
            PrintWriter writer
    ) {
        this.clientId = clientId;
        this.clientName = clientName;
        this.clientIp = clientIp;
        this.clientPort = clientPort;
        this.lastAliveTime = lastAliveTime;
        this.writer = writer;
    }

    public String getClientId() {
        return clientId;
    }

    public String getClientName() {
        return clientName;
    }

    public String getClientIp() {
        return clientIp;
    }

    public int getClientPort() {
        return clientPort;
    }

    public long getLastAliveTime() {
        return lastAliveTime;
    }

    public PrintWriter getWriter() {
        return writer;
    }

    public void update(
            String clientName,
            String clientIp,
            int clientPort,
            long lastAliveTime,
            PrintWriter writer
    ) {
        this.clientName = clientName;
        this.clientIp = clientIp;
        this.clientPort = clientPort;
        this.lastAliveTime = lastAliveTime;
        this.writer = writer;
    }
}