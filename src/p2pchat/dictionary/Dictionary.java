package p2pchat.dictionary;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.HashMap;
import java.util.Map;
public class Dictionary {

    private int serverPort;

    private ServerSocket serverSocket;

    private boolean running;

    private final Map<String, ClientInfo> activeClients = new HashMap<>();

    public Dictionary(int serverPort) {
        this.serverPort = serverPort;
    }

    public void start() {
        try {
            serverSocket = new ServerSocket(serverPort);
            running = true;
            System.out.println("Dictionary started on port " + serverPort);

            startInactiveClientsCleaner();
            startClientListBroadcaster();
            acceptClients();

        } catch (IOException e) {
            running = false;
            System.err.println("Failed to start Dictionary: " + e.getMessage());
        }
    }

    private void acceptClients() {
        while (running) {
            try {
                Socket clientSocket = serverSocket.accept();
                System.out.println("New client connected from: " + clientSocket.getInetAddress());
                new Thread(() -> {
                    handleClientConnection(clientSocket);
                }).start();

            } catch (IOException e) {
                if (running) {
                    System.err.println("Error accepting client connection: " + e.getMessage());
                }
            }
        }
    }
    private void handleClientConnection(Socket socket) {
        try {
            BufferedReader reader = new BufferedReader(
                    new InputStreamReader(socket.getInputStream())
            );

            PrintWriter writer = new PrintWriter(socket.getOutputStream(), true);

            String message;

            while ((message = reader.readLine()) != null) {
                handleClientMessage(message, socket, writer);
            }

        } catch (IOException e) {
            System.err.println("Client connection error: " + e.getMessage());
        } finally {
            try {
                socket.close();
            } catch (IOException e) {
                System.err.println("Error closing socket: " + e.getMessage());
            }
        }
    }

    private void handleClientMessage(String message, Socket socket, PrintWriter writer) {
        if (!isValidMessage(message)) {
            sendError(writer, "Invalid message");
            return;
        }
        if (message.startsWith("ALIVE|")) {
            handleAliveMessage(message, socket, writer);
        } else if (message.startsWith("GET_LIST|")) {
            handleGetListMessage(message, writer);
        } else if (message.startsWith("GET_CLIENT|")) {
            handleGetClientMessage(message, writer);
        } else {
            sendError(writer, "unknown_message");
        }
    }

    private void handleAliveMessage(String message, Socket socket, PrintWriter writer) {
        String[] parts = message.split("\\|");

        if (parts.length != 4) {

            sendError(writer, "INVALID_ALIVE_MESSAGE");

            return;
        }
        String clientId = parts[1];
        String clientName = parts[2];

        int clientPort;
        try {

            clientPort = Integer.parseInt(parts[3]);

        } catch (NumberFormatException e) {

            sendError(writer, "Invalid alive message");

            return;
        }
        String clientIp = socket.getInetAddress().getHostAddress();

        addOrUpdateClient(clientId, clientName, clientIp, clientPort, writer);
    }

    private void handleGetListMessage(String message, PrintWriter writer) {
        String[] parts = message.split("\\|");

        if (parts.length != 2) {
            sendError(writer, "Invalid get list message");

            return;
        }
        String requesterId = parts[1];

        sendActiveClientsList(requesterId, writer);
    }

    private void handleGetClientMessage(String message, PrintWriter writer) {
        String[] parts = message.split("\\|");

        if (parts.length != 2) {
            sendError(writer, "Invalid get client message");
            return;
        }

        String targetClientId = parts[1];

        sendClientInfo(targetClientId, writer);
    }

    private void sendActiveClientsList(String requesterId, PrintWriter writer) {
        String clientsList = buildActiveClientsList(requesterId);

        writer.println(clientsList);
    }

    private void sendClientInfo(String targetClientId, PrintWriter writer) {
        synchronized (activeClients) {
            ClientInfo client = activeClients.get(targetClientId);
            if (client == null) {
                sendError(writer, "CLIENT_NOT_FOUND");
                return;
            }
            writer.println("CLIENT_INFO|" + client.getClientId() + "|" + client.getClientIp() + "|" + client.getClientPort());
        }
    }

    private void addOrUpdateClient(
            String clientId,
            String clientName,
            String clientIp,
            int clientPort,
            PrintWriter writer
    ) {
        synchronized (activeClients) {
            long now = System.currentTimeMillis();

            ClientInfo client = activeClients.get(clientId);

            if (client != null) {
                boolean sameClient =
                        client.getClientName().equals(clientName)
                                && client.getClientIp().equals(clientIp)
                                && client.getClientPort() == clientPort;

                if (sameClient) {
                    client.update(clientName, clientIp, clientPort, now, writer);
                    return;
                }

                writer.println("ERROR|DUPLICATE_CLIENT_ID");
                return;
            }

            System.out.println(
                    "Adding new client: "
                            + clientId
                            + " | name=" + clientName
                            + " | ip=" + clientIp
                            + " | port=" + clientPort
            );

            activeClients.put(
                    clientId,
                    new ClientInfo(clientId, clientName, clientIp, clientPort, now, writer)
            );
        }
    }

    private void startInactiveClientsCleaner() {
        new Thread(() -> {
            while (running) {
                try {
                    removeInactiveClients();
                    Thread.sleep(4000);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
        }).start();
    }
    private void removeInactiveClients() {
        long currentTime = System.currentTimeMillis();
        long timeout = 8000;

        synchronized (activeClients) {
            activeClients.entrySet().removeIf(entry -> {
                ClientInfo client = entry.getValue();
                long diff = currentTime - client.getLastAliveTime();

                if (diff > timeout) {
                    System.out.println("Removing inactive client: " + client.getClientId());
                    return true;
                }

                return false;
            });
        }
    }

    private void startClientListBroadcaster() {
        new Thread(() -> {
            while (running) {
                try {
                    broadcastActiveClientsList();
                    Thread.sleep(3000);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
        }).start();
    }

    private void broadcastActiveClientsList() {
        synchronized (activeClients) {
            for (ClientInfo client : activeClients.values()) {
                String list = buildActiveClientsList(client.getClientId());
                client.getWriter().println(list);
            }
        }
    }

    private String buildActiveClientsList(String requesterId) {
        StringBuilder sb = new StringBuilder("CLIENT_LIST|");

        synchronized (activeClients) {
            boolean first = true;

            for (ClientInfo client : activeClients.values()) {
                if (isSelf(requesterId, client.getClientId())) {
                    continue;
                }

                if (!first) {
                    sb.append(",");
                }

                sb.append(client.getClientId())
                        .append(":")
                        .append(client.getClientName());

                first = false;
            }
        }

        if (sb.toString().equals("CLIENT_LIST|")) {
            return "CLIENT_LIST|EMPTY";
        }

        return sb.toString();
    }


    private boolean isSelf(String requesterId, String targetId) {
        return requesterId != null && requesterId.equals(targetId);
    }

    private boolean isValidMessage(String message) {
        return message != null && !message.trim().isEmpty();
    }

    private void sendError(PrintWriter writer, String errorMessage) {
        writer.println("ERROR|" + errorMessage);
    }


}