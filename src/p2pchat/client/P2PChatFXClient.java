package p2pchat.client;

import javafx.application.Application;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.scene.image.Image;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.*;
import javafx.stage.Stage;

import java.io.*;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public class P2PChatFXClient extends Application {

    private static final String DIRECTORY_HOST = "127.0.0.1";
    private static final int DIRECTORY_PORT = 5000;

    private volatile boolean running = false;

    private String clientId;
    private String clientName;
    private int chatPort;

    private Socket directorySocket;
    private BufferedReader directoryReader;
    private PrintWriter directoryWriter;

    private ServerSocket chatServerSocket;

    private String pendingTargetClientId;
    private String pendingTargetClientName;
    private String pendingChatMessage;

    private final Map<String, ClientEntry> activeClients = new ConcurrentHashMap<>();

    private ListView<ClientEntry> clientsListView;
    private TextArea chatArea;
    private TextField messageField;
    private Label statusLabel;
    private Button sendButton;
    private Button refreshButton;

    @Override
    public void start(Stage stage) {
        stage.setTitle("P2P Chat Client");

        try {
            InputStream iconStream = getClass().getResourceAsStream("/icons/chat.png");
            if (iconStream != null) {
                stage.getIcons().add(new Image(iconStream));
            }
        } catch (Exception ignored) {
        }

        stage.setScene(buildLoginScene(stage));
        stage.setMinWidth(920);
        stage.setMinHeight(620);

        stage.setOnCloseRequest(event -> {
            closeResources();
            Platform.exit();
        });

        stage.show();
    }

    private Scene buildLoginScene(Stage stage) {
        BorderPane root = new BorderPane();
        root.setStyle("""
                -fx-background-color: linear-gradient(to bottom right, #E0EAFF, #F8FAFC);
                """);

        VBox card = new VBox(18);
        card.setAlignment(Pos.CENTER_LEFT);
        card.setPadding(new Insets(34));
        card.setMaxWidth(430);
        card.setStyle("""
                -fx-background-color: rgba(255,255,255,0.96);
                -fx-background-radius: 28;
                -fx-border-radius: 28;
                -fx-border-color: rgba(37,99,235,0.16);
                -fx-border-width: 1;
                -fx-effect: dropshadow(gaussian, rgba(15,23,42,0.18), 30, 0.20, 0, 12);
                """);

        Label logo = new Label("💬");
        logo.setStyle("""
                -fx-font-size: 44px;
                -fx-background-color: #DBEAFE;
                -fx-background-radius: 22;
                -fx-padding: 12 18 12 18;
                """);

        Label title = new Label("P2P Chat");
        title.setStyle("""
                -fx-font-size: 30px;
                -fx-font-weight: bold;
                -fx-text-fill: #0F172A;
                """);

        Label subtitle = new Label("Connect to the Dictionary server and start chatting.");
        subtitle.setStyle("""
                -fx-font-size: 14px;
                -fx-text-fill: #64748B;
                """);

        TextField idField = createInput("Client ID, مثال: c1");
        TextField nameField = createInput("Client name, مثال: Ayman");
        TextField portField = createInput("Chat port, مثال: 6001");

        Button connectButton = new Button("🚀 Connect");
        connectButton.setMaxWidth(Double.MAX_VALUE);
        connectButton.setStyle(primaryButtonStyle());

        Label hint = new Label("Dictionary: " + DIRECTORY_HOST + ":" + DIRECTORY_PORT);
        hint.setStyle("-fx-text-fill: #64748B; -fx-font-size: 12px;");

        connectButton.setOnAction(event -> connectFromLogin(stage, idField, nameField, portField));

        portField.setOnKeyPressed(event -> {
            if (event.getCode() == KeyCode.ENTER) {
                connectFromLogin(stage, idField, nameField, portField);
            }
        });

        card.getChildren().addAll(
                logo,
                title,
                subtitle,
                createFieldBlock("Client ID", idField),
                createFieldBlock("Client Name", nameField),
                createFieldBlock("Chat Port", portField),
                connectButton,
                hint
        );

        root.setCenter(card);
        BorderPane.setAlignment(card, Pos.CENTER);

        return new Scene(root, 920, 620);
    }

    private void connectFromLogin(
            Stage stage,
            TextField idField,
            TextField nameField,
            TextField portField
    ) {
        String id = idField.getText().trim();
        String name = nameField.getText().trim();
        String portText = portField.getText().trim();

        if (id.isEmpty() || name.isEmpty() || portText.isEmpty()) {
            showAlert("Missing Data", "Please enter client ID, name, and chat port.");
            return;
        }

        int port;
        try {
            port = Integer.parseInt(portText);
        } catch (NumberFormatException e) {
            showAlert("Invalid Port", "Chat port must be a number.");
            return;
        }

        this.clientId = id;
        this.clientName = name;
        this.chatPort = port;

        try {
            connectToDictionary();
            startChatServer();
            startAliveSender();
            startDictionaryListener();

            running = true;
            sendAliveMessage();

            stage.setScene(buildChatScene(stage));
            appendSystemMessage("Connected to Dictionary at " + DIRECTORY_HOST + ":" + DIRECTORY_PORT);
            appendSystemMessage("Your chat server is running on port " + chatPort);

        } catch (Exception e) {
            closeResources();
            showAlert("Connection Failed", e.getMessage());
        }
    }

    private Scene buildChatScene(Stage stage) {
        BorderPane root = new BorderPane();
        root.setStyle("-fx-background-color: #F8FAFC;");

        VBox sidebar = buildSidebar();
        VBox chatPanel = buildChatPanel();

        root.setLeft(sidebar);
        root.setCenter(chatPanel);

        return new Scene(root, 1020, 680);
    }

    private VBox buildSidebar() {
        VBox sidebar = new VBox(16);
        sidebar.setPadding(new Insets(20));
        sidebar.setPrefWidth(290);
        sidebar.setStyle("""
                -fx-background-color: #FFFFFF;
                -fx-border-color: #E2E8F0;
                -fx-border-width: 0 1 0 0;
                """);

        Label appTitle = new Label("💬 P2P Chat");
        appTitle.setStyle("""
                -fx-font-size: 24px;
                -fx-font-weight: bold;
                -fx-text-fill: #0F172A;
                """);

        Label userInfo = new Label("👤 " + clientName + "  •  " + clientId);
        userInfo.setStyle("""
                -fx-font-size: 13px;
                -fx-text-fill: #64748B;
                """);

        statusLabel = new Label("🟢 Online");
        statusLabel.setStyle("""
                -fx-background-color: #DCFCE7;
                -fx-text-fill: #166534;
                -fx-background-radius: 999;
                -fx-padding: 6 12 6 12;
                -fx-font-size: 12px;
                -fx-font-weight: bold;
                """);

        HBox statusBox = new HBox(statusLabel);
        statusBox.setAlignment(Pos.CENTER_LEFT);

        Label activeTitle = new Label("Active Clients");
        activeTitle.setStyle("""
                -fx-font-size: 15px;
                -fx-font-weight: bold;
                -fx-text-fill: #334155;
                """);

        clientsListView = new ListView<>();
        clientsListView.setPlaceholder(new Label("No active clients"));
        clientsListView.setStyle("""
                -fx-background-color: transparent;
                -fx-control-inner-background: transparent;
                -fx-border-color: transparent;
                """);

        clientsListView.setCellFactory(list -> new ListCell<>() {
            @Override
            protected void updateItem(ClientEntry item, boolean empty) {
                super.updateItem(item, empty);

                if (empty || item == null) {
                    setText(null);
                    setGraphic(null);
                    setStyle("-fx-background-color: transparent;");
                    return;
                }

                Label avatar = new Label("👤");
                avatar.setStyle("""
                        -fx-font-size: 18px;
                        -fx-background-color: #DBEAFE;
                        -fx-background-radius: 14;
                        -fx-padding: 8;
                        """);

                Label name = new Label(item.name());
                name.setStyle("""
                        -fx-font-size: 14px;
                        -fx-font-weight: bold;
                        -fx-text-fill: #0F172A;
                        """);

                Label id = new Label(item.id());
                id.setStyle("""
                        -fx-font-size: 12px;
                        -fx-text-fill: #64748B;
                        """);

                VBox texts = new VBox(2, name, id);

                HBox row = new HBox(12, avatar, texts);
                row.setAlignment(Pos.CENTER_LEFT);
                row.setPadding(new Insets(10));
                row.setStyle("""
                        -fx-background-color: #F8FAFC;
                        -fx-background-radius: 16;
                        -fx-border-color: #E2E8F0;
                        -fx-border-radius: 16;
                        """);

                setGraphic(row);
                setText(null);
                setStyle("-fx-background-color: transparent; -fx-padding: 5 0 5 0;");
            }
        });

        refreshButton = new Button("🔄 Refresh");
        refreshButton.setMaxWidth(Double.MAX_VALUE);
        refreshButton.setStyle(secondaryButtonStyle());
        refreshButton.setOnAction(event -> requestActiveClientsList());

        Button exitButton = new Button("🚪 Exit");
        exitButton.setMaxWidth(Double.MAX_VALUE);
        exitButton.setStyle(dangerButtonStyle());
        exitButton.setOnAction(event -> {
            closeResources();
            Platform.exit();
        });

        sidebar.getChildren().addAll(
                appTitle,
                userInfo,
                statusBox,
                new Separator(),
                activeTitle,
                clientsListView,
                refreshButton,
                exitButton
        );

        VBox.setVgrow(clientsListView, Priority.ALWAYS);

        return sidebar;
    }

    private VBox buildChatPanel() {
        VBox chatPanel = new VBox(14);
        chatPanel.setPadding(new Insets(20));
        chatPanel.setStyle("-fx-background-color: #F8FAFC;");

        HBox header = new HBox(12);
        header.setAlignment(Pos.CENTER_LEFT);
        header.setPadding(new Insets(16));
        header.setStyle("""
                -fx-background-color: #FFFFFF;
                -fx-background-radius: 22;
                -fx-border-color: #E2E8F0;
                -fx-border-radius: 22;
                """);

        Label chatIcon = new Label("📨");
        chatIcon.setStyle("""
                -fx-font-size: 24px;
                -fx-background-color: #DBEAFE;
                -fx-background-radius: 16;
                -fx-padding: 8 12 8 12;
                """);

        VBox headerTexts = new VBox(3);
        Label title = new Label("Messages");
        title.setStyle("""
                -fx-font-size: 20px;
                -fx-font-weight: bold;
                -fx-text-fill: #0F172A;
                """);

        Label subtitle = new Label("Select a client from the left list, write a message, then send.");
        subtitle.setStyle("""
                -fx-font-size: 13px;
                -fx-text-fill: #64748B;
                """);

        headerTexts.getChildren().addAll(title, subtitle);
        header.getChildren().addAll(chatIcon, headerTexts);

        chatArea = new TextArea();
        chatArea.setEditable(false);
        chatArea.setWrapText(true);
        chatArea.setStyle("""
                -fx-font-size: 14px;
                -fx-text-fill: #0F172A;
                -fx-background-color: #FFFFFF;
                -fx-control-inner-background: #FFFFFF;
                -fx-background-radius: 22;
                -fx-border-color: #E2E8F0;
                -fx-border-radius: 22;
                -fx-padding: 12;
                """);

        HBox inputBar = new HBox(10);
        inputBar.setAlignment(Pos.CENTER);
        inputBar.setPadding(new Insets(14));
        inputBar.setStyle("""
                -fx-background-color: #FFFFFF;
                -fx-background-radius: 22;
                -fx-border-color: #E2E8F0;
                -fx-border-radius: 22;
                """);

        messageField = new TextField();
        messageField.setPromptText("Write your message...");
        messageField.setStyle("""
                -fx-background-color: #F8FAFC;
                -fx-background-radius: 16;
                -fx-border-color: #E2E8F0;
                -fx-border-radius: 16;
                -fx-padding: 12;
                -fx-font-size: 14px;
                """);

        sendButton = new Button("Send ➜");
        sendButton.setStyle(primaryButtonStyle());
        sendButton.setOnAction(event -> sendSelectedClientMessage());

        messageField.setOnKeyPressed(event -> {
            if (event.getCode() == KeyCode.ENTER) {
                sendSelectedClientMessage();
            }
        });

        inputBar.getChildren().addAll(messageField, sendButton);
        HBox.setHgrow(messageField, Priority.ALWAYS);

        chatPanel.getChildren().addAll(header, chatArea, inputBar);
        VBox.setVgrow(chatArea, Priority.ALWAYS);

        return chatPanel;
    }

    private void connectToDictionary() throws IOException {
        directorySocket = new Socket(DIRECTORY_HOST, DIRECTORY_PORT);
        directoryReader = new BufferedReader(new InputStreamReader(directorySocket.getInputStream()));
        directoryWriter = new PrintWriter(directorySocket.getOutputStream(), true);
        running = true;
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

        aliveThread.setDaemon(true);
        aliveThread.start();
    }

    private void sendAliveMessage() {
        if (directoryWriter == null) {
            return;
        }

        directoryWriter.println("ALIVE|" + clientId + "|" + clientName + "|" + chatPort);
    }

    private void startDictionaryListener() {
        Thread listenerThread = new Thread(() -> {
            try {
                String message;

                while (running
                        && directorySocket != null
                        && !directorySocket.isClosed()
                        && (message = directoryReader.readLine()) != null) {
                    handleDictionaryMessage(message);
                }

            } catch (IOException e) {
                if (running) {
                    appendSystemMessage("Dictionary connection lost: " + e.getMessage());
                }
            }
        });

        listenerThread.setDaemon(true);
        listenerThread.start();
    }

    private void handleDictionaryMessage(String message) {
        if (message == null || message.trim().isEmpty()) {
            return;
        }

        if (message.startsWith("CLIENT_LIST|")) {
            handleClientListMessage(message);
        } else if (message.startsWith("CLIENT_INFO|")) {
            handleClientInfoMessage(message);
        } else if (message.startsWith("ERROR|")) {
            handleErrorMessage(message);
        } else {
            appendSystemMessage("Unknown Dictionary message: " + message);
        }
    }

    private void handleClientListMessage(String message) {
        String[] parts = message.split("\\|", 2);

        activeClients.clear();

        if (parts.length != 2 || parts[1].isBlank() || parts[1].equals("EMPTY")) {
            Platform.runLater(() -> clientsListView.getItems().clear());
            return;
        }

        String[] clients = parts[1].split(",");

        for (String client : clients) {
            String[] info = client.split(":", 2);

            if (info.length == 2) {
                activeClients.put(info[0], new ClientEntry(info[0], info[1]));
            }
        }

        List<ClientEntry> sortedClients = new ArrayList<>(activeClients.values());
        sortedClients.sort(Comparator.comparing(ClientEntry::id));

        Platform.runLater(() -> clientsListView.getItems().setAll(sortedClients));
    }

    private void handleClientInfoMessage(String message) {
        String[] parts = message.split("\\|");

        if (parts.length != 4) {
            appendSystemMessage("Invalid CLIENT_INFO message: " + message);
            return;
        }

        String targetClientId = parts[1];
        String targetIp = parts[2];

        int targetPort;
        try {
            targetPort = Integer.parseInt(parts[3]);
        } catch (NumberFormatException e) {
            appendSystemMessage("Invalid target port: " + parts[3]);
            return;
        }

        if (pendingTargetClientId != null
                && pendingChatMessage != null
                && pendingTargetClientId.equals(targetClientId)) {

            sendChatMessage(targetIp, targetPort, pendingTargetClientName, pendingChatMessage);

            pendingTargetClientId = null;
            pendingTargetClientName = null;
            pendingChatMessage = null;
        }
    }

    private void handleErrorMessage(String message) {
        String[] parts = message.split("\\|", 2);
        String error = parts.length == 2 ? parts[1] : "Unknown error";

        if ("DUPLICATE_CLIENT_ID".equals(error)) {
            appendSystemMessage("This client ID is already active. Please restart with another ID.");

            Platform.runLater(() -> {
                showAlert("Duplicate Client ID", "This client ID is already active.");
                closeResources();
                Platform.exit();
            });

            return;
        }

        appendSystemMessage("Dictionary error: " + error);
    }

    private void requestActiveClientsList() {
        if (directoryWriter == null) {
            appendSystemMessage("Not connected to Dictionary.");
            return;
        }

        directoryWriter.println("GET_LIST|" + clientId);
    }

    private void requestClientInfo(String targetClientId) {
        if (directoryWriter == null) {
            appendSystemMessage("Not connected to Dictionary.");
            return;
        }

        directoryWriter.println("GET_CLIENT|" + targetClientId);
    }

    private void sendSelectedClientMessage() {
        ClientEntry selectedClient = clientsListView.getSelectionModel().getSelectedItem();

        if (selectedClient == null) {
            showAlert("No Client Selected", "Please select a client from the active clients list.");
            return;
        }

        if (selectedClient.id().equals(clientId)) {
            showAlert("Invalid Target", "You cannot chat with yourself.");
            return;
        }

        String message = messageField.getText().trim();

        if (message.isEmpty()) {
            return;
        }

        pendingTargetClientId = selectedClient.id();
        pendingTargetClientName = selectedClient.name();
        pendingChatMessage = message;

        messageField.clear();

        requestClientInfo(selectedClient.id());
    }

    private void sendChatMessage(
            String targetIp,
            int targetPort,
            String targetName,
            String message
    ) {
        Thread senderThread = new Thread(() -> {
            try (
                    Socket chatSocket = new Socket(targetIp, targetPort);
                    PrintWriter chatWriter = new PrintWriter(chatSocket.getOutputStream(), true)
            ) {
                String chatMessage = "CHAT|" + clientId + "|" + clientName + "|" + message;
                chatWriter.println(chatMessage);

                appendOutgoingMessage(targetName, message);

            } catch (IOException e) {
                appendSystemMessage("Failed to send message: " + e.getMessage());
            }
        });

        senderThread.setDaemon(true);
        senderThread.start();
    }

    private void startChatServer() throws IOException {
        try {
            chatServerSocket = new ServerSocket(chatPort);
        } catch (IOException e) {
            chatServerSocket = new ServerSocket(0);
            chatPort = chatServerSocket.getLocalPort();
        }

        Thread chatServerThread = new Thread(() -> {
            while (running && chatServerSocket != null && !chatServerSocket.isClosed()) {
                try {
                    Socket incomingSocket = chatServerSocket.accept();

                    Thread handlerThread = new Thread(() -> handleIncomingChat(incomingSocket));
                    handlerThread.setDaemon(true);
                    handlerThread.start();

                } catch (IOException e) {
                    if (running) {
                        appendSystemMessage("Chat server error: " + e.getMessage());
                    }
                    break;
                }
            }
        });

        chatServerThread.setDaemon(true);
        chatServerThread.start();
    }

    private void handleIncomingChat(Socket socket) {
        try (
                BufferedReader chatReader = new BufferedReader(
                        new InputStreamReader(socket.getInputStream())
                )
        ) {
            String message = chatReader.readLine();

            if (message == null || !message.startsWith("CHAT|")) {
                appendSystemMessage("Received invalid chat message.");
                return;
            }

            String[] parts = message.split("\\|", 4);

            if (parts.length != 4) {
                appendSystemMessage("Invalid CHAT message format.");
                return;
            }

            String senderId = parts[1];
            String senderName = parts[2];
            String messageText = parts[3];

            appendIncomingMessage(senderName, senderId, messageText);

        } catch (IOException e) {
            appendSystemMessage("Error receiving chat message: " + e.getMessage());
        } finally {
            try {
                socket.close();
            } catch (IOException ignored) {
            }
        }
    }

    private void appendIncomingMessage(String senderName, String senderId, String message) {
        Platform.runLater(() -> {
            chatArea.appendText("\n");
            chatArea.appendText("━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━\n");
            chatArea.appendText("📩 " + senderName + " (" + senderId + ")\n");
            chatArea.appendText(message + "\n");
        });
    }

    private void appendOutgoingMessage(String targetName, String message) {
        Platform.runLater(() -> {
            chatArea.appendText("\n");
            chatArea.appendText("━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━\n");
            chatArea.appendText("📤 Me → " + targetName + "\n");
            chatArea.appendText(message + "\n");
        });
    }

    private void appendSystemMessage(String message) {
        Platform.runLater(() -> {
            if (chatArea != null) {
                chatArea.appendText("\n⚙ " + message + "\n");
            }
        });
    }

    private VBox createFieldBlock(String labelText, TextField field) {
        Label label = new Label(labelText);
        label.setStyle("""
                -fx-font-size: 13px;
                -fx-font-weight: bold;
                -fx-text-fill: #334155;
                """);

        VBox box = new VBox(7, label, field);
        return box;
    }

    private TextField createInput(String prompt) {
        TextField field = new TextField();
        field.setPromptText(prompt);
        field.setStyle("""
                -fx-background-color: #F8FAFC;
                -fx-background-radius: 16;
                -fx-border-color: #CBD5E1;
                -fx-border-radius: 16;
                -fx-padding: 12;
                -fx-font-size: 14px;
                """);
        return field;
    }

    private String primaryButtonStyle() {
        return """
                -fx-background-color: #2563EB;
                -fx-text-fill: white;
                -fx-background-radius: 16;
                -fx-padding: 12 18 12 18;
                -fx-font-size: 14px;
                -fx-font-weight: bold;
                -fx-cursor: hand;
                """;
    }

    private String secondaryButtonStyle() {
        return """
                -fx-background-color: #EFF6FF;
                -fx-text-fill: #1D4ED8;
                -fx-background-radius: 16;
                -fx-padding: 11 16 11 16;
                -fx-font-size: 13px;
                -fx-font-weight: bold;
                -fx-cursor: hand;
                """;
    }

    private String dangerButtonStyle() {
        return """
                -fx-background-color: #FEF2F2;
                -fx-text-fill: #DC2626;
                -fx-background-radius: 16;
                -fx-padding: 11 16 11 16;
                -fx-font-size: 13px;
                -fx-font-weight: bold;
                -fx-cursor: hand;
                """;
    }

    private void showAlert(String title, String message) {
        Alert alert = new Alert(Alert.AlertType.INFORMATION);
        alert.setTitle(title);
        alert.setHeaderText(null);
        alert.setContentText(message);
        alert.showAndWait();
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
            System.err.println("Error closing resources: " + e.getMessage());
        }
    }

    private record ClientEntry(String id, String name) {
        @Override
        public String toString() {
            return id + " - " + name;
        }
    }

    public static void main(String[] args) {
        launch(args);
    }
}