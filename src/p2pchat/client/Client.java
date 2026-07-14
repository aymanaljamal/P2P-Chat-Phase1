package p2pchat.client;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.HashMap;
import java.util.Map;
import java.util.Scanner;
//volatile
public class Client {
    private boolean running = true;
    private String clientId;

    private String clientName;

    private int chatPort;

    private String directoryHost;

    private int directoryPort;

    private Socket directorySocket;

    private BufferedReader reader;

    private PrintWriter writer;

    private ServerSocket chatServerSocket;

    private String pendingTargetClientId;

    private String pendingChatMessage;

    private final Map<String, String> activeClients = new HashMap<>();
    public Client(
            String clientId,
            String clientName,
            int chatPort,
            String directoryHost,
            int directoryPort
    ) {
        this.clientId = clientId;
        this.clientName = clientName;
        this.chatPort = chatPort;
        this.directoryHost = directoryHost;
        this.directoryPort = directoryPort;
    }

    public void start() {
        try {
            connectToRegistry();
            startChatServer();
            startAliveSender();
            startRegistryListener();
            handleUserInput();

        } catch (Exception e) {
            System.err.println("Failed to start Client: " + e.getMessage());
            closeResources();
        }
    }

    private void connectToRegistry() throws IOException {
        directorySocket = new Socket(directoryHost, directoryPort);
        reader = new BufferedReader(new InputStreamReader(directorySocket.getInputStream()));
        writer = new PrintWriter(directorySocket.getOutputStream(), true);

        System.out.println("Connected to Dictionary at " + directoryHost + ":" + directoryPort);
    }

    private void startAliveSender() {
        Thread aliveThread = new Thread(() -> {
            while (running && directorySocket != null && !directorySocket.isClosed()) {
                sendAliveMessage();

                try {
                    Thread.sleep(1000);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
        });

        aliveThread.start();
    }

    private void sendAliveMessage() {
        if (writer == null || directorySocket == null || directorySocket.isClosed()) {
            return;
        }

        writer.println("ALIVE|" + clientId + "|" + clientName + "|" + chatPort);
    }

    private void startRegistryListener() {
        Thread listenerThread = new Thread(() -> {
            try {
                String message;

                while (running
                        && directorySocket != null
                        && !directorySocket.isClosed()
                        && (message = reader.readLine()) != null) {
                    handleRegistryMessage(message);
                }

            } catch (IOException e) {
                if (running) {
                    System.err.println("Registry listener error: " + e.getMessage());
                }
            }
        });

        listenerThread.start();
    }

    private void handleRegistryMessage(String message) {
        if (!isValidMessage(message)) {
            System.err.println("Invalid message from Dictionary.");
            return;
        }

        if (message.startsWith("CLIENT_LIST|")) {
            handleClientListMessage(message);
        } else if (message.startsWith("CLIENT_INFO|")) {
            handleClientInfoMessage(message);
        } else if (message.startsWith("ERROR|")) {
            handleErrorMessage(message);
        } else {
            System.err.println("Unknown message from Dictionary: " + message);
        }
    }

    private void handleClientListMessage(String message) {
        clearActiveClients();

        String[] parts = message.split("\\|", 2);

        if (parts.length != 2 || parts[1].isEmpty() || parts[1].equals("EMPTY")) {
            return;
        }

        String[] clients = parts[1].split(",");

        for (String client : clients) {
            String[] info = client.split(":", 2);

            if (info.length == 2) {
                addOrUpdateActiveClient(info[0], info[1]);
            }
        }
    }

    private void handleClientInfoMessage(String message) {
        String[] parts = message.split("\\|");

        if (parts.length != 4) {
            System.err.println("Invalid CLIENT_INFO message format: " + message);
            return;
        }

        String targetClientId = parts[1];
        String targetIp = parts[2];

        int targetPort;

        try {
            targetPort = Integer.parseInt(parts[3]);
        } catch (NumberFormatException e) {
            System.err.println("Invalid port in CLIENT_INFO message: " + parts[3]);
            return;
        }

        if (pendingTargetClientId != null
                && pendingChatMessage != null
                && pendingTargetClientId.equals(targetClientId)) {

            sendChatMessage(targetIp, targetPort, pendingChatMessage);

            pendingTargetClientId = null;
            pendingChatMessage = null;

        } else {
            System.out.println();
            System.out.println("Client Info - ID: " + targetClientId
                    + ", IP: " + targetIp
                    + ", Port: " + targetPort);
        }
    }
    private void handleErrorMessage(String message) {
        String[] parts = message.split("\\|", 2);

        if (parts.length != 2) {
            System.err.println("Unknown error from Dictionary.");
            return;
        }

        String errorMessage = parts[1];

        if (errorMessage.equals("DUPLICATE_CLIENT_ID")) {
            terminateClient("This client ID is already active. Please restart with another ID.");
            return;
        }

        System.err.println("Dictionary error: " + errorMessage);
    }
    private void startChatServer() {
        try {
            try {
                chatServerSocket = new ServerSocket(chatPort);
            } catch (IOException e) {
                System.err.println("Port " + chatPort + " is already in use.");
                System.err.println("Choosing an available port automatically...");

                chatServerSocket = new ServerSocket(0);
                chatPort = chatServerSocket.getLocalPort();
            }

            System.out.println("Chat server started on port " + chatPort);

            Thread chatServerThread = new Thread(() -> {
                while (running && chatServerSocket != null && !chatServerSocket.isClosed()) {
                    try {
                        Socket incomingSocket = chatServerSocket.accept();

                        Thread chatHandlerThread = new Thread(() -> {
                            handleIncomingChat(incomingSocket);
                        });

                        chatHandlerThread.start();

                    } catch (IOException e) {
                        if (chatServerSocket != null && !chatServerSocket.isClosed()) {
                            System.err.println("Error accepting chat connection: " + e.getMessage());
                        }
                        break;
                    }
                }
            });

            chatServerThread.start();

        } catch (IOException e) {
            System.err.println("Failed to start chat server: " + e.getMessage());
        }
    }
    private void handleIncomingChat(Socket socket) {
        try {
            BufferedReader chatReader = new BufferedReader(
                    new InputStreamReader(socket.getInputStream())
            );

            String message = chatReader.readLine();

            if (message == null || !message.startsWith("CHAT|")) {
                System.err.println("Received invalid chat message.");
                return;
            }

            String[] parts = message.split("\\|", 4);

            if (parts.length != 4) {
                System.err.println("Invalid CHAT message format: " + message);
                return;
            }

            String senderId = parts[1];
            String senderName = parts[2];
            String messageText = parts[3];

            System.out.println();
            System.out.println("[" + senderName + " - " + senderId + "]: " + messageText);
            System.out.print("> ");

        } catch (IOException e) {
            System.err.println("Error handling incoming chat: " + e.getMessage());
        } finally {
            try {
                socket.close();
            } catch (IOException e) {
                System.err.println("Error closing chat socket: " + e.getMessage());
            }
        }
    }

    private void handleUserInput() {
        Scanner scanner = new Scanner(System.in);

        System.out.println();
        System.out.println("Commands:");
        System.out.println("list");
        System.out.println("refresh");
        System.out.println("chat <clientId> <message>");
        System.out.println("exit");

        while (true) {
            System.out.print("> ");

            String input = scanner.nextLine();

            if (input == null || input.trim().isEmpty()) {
                continue;
            }

            input = input.trim();

            if (input.equalsIgnoreCase("list")) {
                printActiveClients();

            } else if (input.equalsIgnoreCase("refresh")) {
                requestActiveClientsList();

            } else if (input.startsWith("chat ")) {
                String[] parts = input.split(" ", 3);

                if (parts.length < 3) {
                    System.out.println("Usage: chat clientId message");
                    continue;
                }

                String targetClientId = parts[1];
                String chatMessage = parts[2];

                if (isSelf(targetClientId)) {
                    System.out.println("You cannot chat with yourself.");
                    continue;
                }

                pendingTargetClientId = targetClientId;
                pendingChatMessage = chatMessage;

                requestClientInfo(targetClientId);

            } else if (input.equalsIgnoreCase("exit")) {
                closeResources();
                break;

            } else {
                System.out.println("Unknown command.");
            }
        }
    }

    private void requestActiveClientsList() {
        if (writer == null) {
            System.err.println("Not connected to Dictionary.");
            return;
        }

        writer.println("GET_LIST|" + clientId);
    }

    private void requestClientInfo(String targetClientId) {
        if (writer == null) {
            System.err.println("Not connected to Dictionary.");
            return;
        }

        writer.println("GET_CLIENT|" + targetClientId);
    }

    private void sendChatMessage(String targetIp, int targetPort, String message) {
        try {
            Socket chatSocket = new Socket(targetIp, targetPort);

            PrintWriter chatWriter = new PrintWriter(chatSocket.getOutputStream(), true);

            String chatMessage = "CHAT|" + clientId + "|" + clientName + "|" + message;

            chatWriter.println(chatMessage);

            chatSocket.close();

            System.out.println("Message sent.");

        } catch (IOException e) {
            System.err.println("Failed to send chat message: " + e.getMessage());
        }
    }

    private void addOrUpdateActiveClient(String id, String name) {
        synchronized (activeClients) {
            activeClients.put(id, name);
        }
    }



    private void clearActiveClients() {
        synchronized (activeClients) {
            activeClients.clear();
        }
    }

    private void printActiveClients() {
        synchronized (activeClients) {
            if (activeClients.isEmpty()) {
                System.out.println("No active clients.");
                return;
            }

            System.out.println("Active clients:");

            for (Map.Entry<String, String> entry : activeClients.entrySet()) {
                System.out.println(entry.getKey() + " - " + entry.getValue());
            }
        }
    }

    private boolean isSelf(String id) {
        return clientId != null && clientId.equals(id);
    }

    private boolean isValidMessage(String message) {
        return message != null && !message.trim().isEmpty();
    }
    private void terminateClient(String reason) {
        System.err.println(reason);

        closeResources();

        System.err.println("Client terminated.");

        System.exit(0);
    }
    private void closeResources() {
        running = false;

        try {
            if (directorySocket != null && !directorySocket.isClosed()) {
                directorySocket.close();
            }

            if (chatServerSocket != null && !chatServerSocket.isClosed()) {
                chatServerSocket.close();
            }

        } catch (IOException e) {
            System.err.println("Error closing client resources: " + e.getMessage());
        }
    }
}