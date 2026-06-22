import java.io.*;
import java.net.*;
import java.util.Map;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Clasa ClientHandler - gestionează comunicarea cu un singur client (post).
 *
 * EXECUȚIE PARALELĂ: Fiecare ClientHandler rulează într-un thread separat,
 * permițând servirea simultană a mai multor posturi. Serverul creează un
 * ClientHandler thread pentru fiecare conexiune acceptată.
 *
 * RESURSE PROTEJATE:
 *   - TrainState: protejat intern prin ReentrantLock
 *   - controlLock: ReentrantLock partajat între toți handlerii - asigură
 *     că doar un post poate modifica viteza trenului la un moment dat
 *   - PrintWriter out: protejat prin synchronized pe sendMessage()
 *
 * RACE CONDITIONS EVITATE:
 *   - Două posturi trimit FRANARE simultan → controlLock serializează accesul
 *   - Broadcast + răspuns individual → synchronized pe sendMessage()
 */
public class ClientHandler implements Runnable {
    private final Socket socket;
    private final TrainState trainState;
    private final ConnectionManager connectionManager;
    private final Logger logger;

    /**
     * EXCLUDERE MUTUALĂ: controlLock este partajat între TOȚI ClientHandler-ii.
     * Asigură că doar un post poate modifica viteza trenului la un moment dat.
     */
    private final ReentrantLock controlLock;

    private PrintWriter out;
    private BufferedReader in;
    private String clientName = "Unknown";
    private volatile boolean connected = true;

    public ClientHandler(Socket socket, TrainState trainState, ConnectionManager connectionManager,
                         Logger logger, ReentrantLock controlLock) {
        this.socket = socket;
        this.trainState = trainState;
        this.connectionManager = connectionManager;
        this.logger = logger;
        this.controlLock = controlLock;

        try {
            this.out = new PrintWriter(socket.getOutputStream(), true);
            this.in = new BufferedReader(new InputStreamReader(socket.getInputStream()));
        } catch (IOException e) {
            logger.log("Eroare la initializarea ClientHandler: " + e.getMessage());
            connected = false;
        }
    }

    /**
     * Bucla principală a thread-ului ClientHandler.
     * Trimite starea inițială și apoi ascultă mesaje de la client.
     */
    @Override
    public void run() {
        try {
            // La conectare, trimite starea completă a trenului
            String initialState = MessageProtocol.createUpdate(
                trainState.getSpeed(), trainState.getPosition(),
                trainState.getStatus(), trainState.getFailureType(),
                trainState.getBrakeForce()
            );
            sendMessage(initialState);

            String line;
            while (connected && (line = in.readLine()) != null) {
                processMessage(line);
            }
        } catch (IOException e) {
            logger.log("Conexiune pierduta cu " + clientName + ": " + e.getMessage());
        } finally {
            connected = false;
            connectionManager.removeClient(this);
            close();
        }
    }

    /**
     * Procesează un mesaj primit de la client.
     *
     * EXCLUDERE MUTUALĂ: Comenzile FRANARE și RESET folosesc controlLock
     * pentru a serializa accesul la modificarea stării trenului.
     * Acest mecanism previne race conditions când două posturi trimit
     * comenzi simultan.
     */
    private void processMessage(String json) {
        Map<String, String> msg = MessageProtocol.parse(json);
        String type = msg.getOrDefault("type", "UNKNOWN");

        switch (type) {
            case "CONNECT":
                clientName = msg.getOrDefault("source", "Unknown");
                logger.log("client connected: " + clientName);
                // Trimite starea completă la conectare/reconectare
                String state = MessageProtocol.createUpdate(
                    trainState.getSpeed(), trainState.getPosition(),
                    trainState.getStatus(), trainState.getFailureType(),
                    trainState.getBrakeForce()
                );
                sendMessage(state);
                break;

            case "ACCELERARE_START":
                controlLock.lock();
                try {
                    logger.log("accelerate START de la " + msg.getOrDefault("source", clientName));
                    trainState.setAccelerating(true);
                    sendMessage(MessageProtocol.createAck("SERVER", "ACCELERARE_START"));
                } finally {
                    controlLock.unlock();
                }
                break;

            case "ACCELERARE_STOP":
                controlLock.lock();
                try {
                    logger.log("accelerate STOP de la " + msg.getOrDefault("source", clientName));
                    trainState.setAccelerating(false);
                    sendMessage(MessageProtocol.createAck("SERVER", "ACCELERARE_STOP"));
                } finally {
                    controlLock.unlock();
                }
                break;

            case "FRANARE_START":
                controlLock.lock();
                try {
                    logger.log("brake START de la " + msg.getOrDefault("source", clientName));
                    trainState.setBraking(true);
                    sendMessage(MessageProtocol.createAck("SERVER", "FRANARE_START"));
                } finally {
                    controlLock.unlock();
                }
                break;

            case "FRANARE_STOP":
                controlLock.lock();
                try {
                    logger.log("brake STOP de la " + msg.getOrDefault("source", clientName));
                    trainState.setBraking(false);
                    sendMessage(MessageProtocol.createAck("SERVER", "FRANARE_STOP"));
                } finally {
                    controlLock.unlock();
                }
                break;

            case "RESET":
                /**
                 * EXCLUDERE MUTUALĂ prin controlLock:
                 * Previne modificarea simultană a stării trenului
                 * de către mai multe posturi.
                 */
                controlLock.lock();
                try {
                    String src = msg.getOrDefault("source", clientName);
                    logger.log("reset command de la " + src);
                    trainState.resetFailure();

                    sendMessage(MessageProtocol.createAck("SERVER", "RESET"));

                    String upd = MessageProtocol.createUpdate(
                        trainState.getSpeed(), trainState.getPosition(),
                        trainState.getStatus(), trainState.getFailureType(),
                        trainState.getBrakeForce()
                    );
                    connectionManager.broadcast(upd);
                } finally {
                    controlLock.unlock();
                }
                break;

            case "ACK":
                String origType = msg.getOrDefault("originalType", "");
                logger.log("ack received de la " + clientName + " pentru " + origType);
                break;

            case "PING":
                sendMessage(MessageProtocol.createPong("SERVER"));
                break;

            case "PONG":
                // Client a răspuns la ping - conexiunea este activă
                break;

            default:
                logger.log("Mesaj necunoscut de la " + clientName + ": " + type);
        }
    }

    /**
     * Trimite un mesaj către client.
     * SINCRONIZARE: synchronized previne trimiterea simultană de mesaje
     * din thread-uri diferite (broadcast din Thread 1/2 + răspunsuri individuale).
     */
    public synchronized void sendMessage(String message) {
        if (connected && out != null) {
            out.println(message);
        }
    }

    /** Verifică dacă clientul este încă conectat. */
    public boolean isConnected() {
        return connected && socket != null && !socket.isClosed();
    }

    /** Returnează numele clientului (ex: "Postul1", "Postul2"). */
    public String getClientName() {
        return clientName;
    }

    /** Închide conexiunea cu clientul. */
    public void close() {
        connected = false;
        try {
            if (socket != null && !socket.isClosed()) socket.close();
        } catch (IOException e) {
            // ignorăm eroarea la închidere
        }
    }
}
