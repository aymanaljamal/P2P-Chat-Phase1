package p2pchat.client;

import java.util.Scanner;

public class ClientMain {

    public static void main(String[] args) {
        Scanner scanner = new Scanner(System.in);

        System.out.print("Enter client ID: ");
        String clientId = scanner.nextLine();

        System.out.print("Enter client name: ");
        String clientName = scanner.nextLine();

        System.out.print("Enter chat port: ");
        int chatPort = Integer.parseInt(scanner.nextLine());

        String directoryHost = "127.0.0.1";
        int directoryPort = 5000;

        Client client = new Client(
                clientId,
                clientName,
                chatPort,
                directoryHost,
                directoryPort
        );

        client.start();
    }
}