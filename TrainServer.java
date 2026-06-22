import java.io.*;
import java.net.*;
import java.util.Random;
import java.util.concurrent.locks.ReentrantLock;

/**
 * TrainServer - Sistemul central de control al trenului.
 *
 * ═══════════════════════════════════════════════════════════════════
 * EXECUȚIE PARALELĂ - Thread-uri active simultan:
 * ═══════════════════════════════════════════════════════════════════
 *   Thread 1 - PositionUpdater:  Actualizează poziția trenului la fiecare 1 secundă
 *   Thread 2 - FailureGenerator: Generează avarii aleatoare la 10-20 secunde
 *   Thread 3 - ConnectionManager: Acceptă conexiuni noi de la posturi (thread principal)
 *   Thread 4 - SystemMonitor:    Verifică periodic starea sistemului
 *   Thread 5 - HeartbeatService: Trimite PING periodic
 *   Thread N - ClientHandler:    Câte un thread per client conectat
 *
 * ═══════════════════════════════════════════════════════════════════
 * COMUNICARE DISTRIBUITĂ:
 * ═══════════════════════════════════════════════════════════════════
 *   - Comunică cu posturile prin TCP sockets pe localhost:5000
 *   - Protocol bazat pe mesaje JSON (newline-delimited)
 *   - Propagare evenimente critice (AVARIE) cu confirmare (ACK)
 *   - Broadcast stare tren către toate posturile
 *
 * ═══════════════════════════════════════════════════════════════════
 * SINCRONIZARE ȘI EXCLUDERE MUTUALĂ:
 * ═══════════════════════════════════════════════════════════════════
 *   - TrainState: protejat intern prin ReentrantLock
 *   - controlLock: asigură că doar un post poate modifica viteza
 *   - CopyOnWriteArrayList: thread-safe pentru lista de clienți
 *   - synchronized pe Logger și sendMessage()
 */
public class TrainServer {
    private static final int PORT = 5000;

    private final TrainState trainState = new TrainState();
    private final Logger logger = new Logger("server_log.txt", "SERVER");
    private final ConnectionManager connectionManager = new ConnectionManager(logger);

    /**
     * EXCLUDERE MUTUALĂ: controlLock este partajat între toți ClientHandler-ii.
     * Asigură că doar un post poate modifica viteza trenului la un moment dat,
     * prevenind race conditions la comenzi simultane FRANARE/RESET.
     */
    private final ReentrantLock controlLock = new ReentrantLock();
    private volatile boolean running = true;

    // Tipuri de avarii posibile
    private static final String[] FAILURE_TYPES = {
        "ENGINE_FAILURE", "BRAKE_FAILURE", "SIGNAL_LOSS", "OVERHEAT"
    };

    public void start() {
        logger.log("=== TrainServer pornit pe portul " + PORT + " ===");

        /**
         * EXECUȚIE PARALELĂ: Se lansează 4+ thread-uri care rulează SIMULTAN.
         * Fiecare thread are o responsabilitate distinctă, demonstrând
         * programarea paralelă și concurentă.
         */

        // Thread 1 - Actualizare poziție tren (la fiecare 1 secundă)
        Thread positionUpdater = new Thread(this::positionUpdaterTask, "PositionUpdater");
        positionUpdater.setDaemon(true);
        positionUpdater.start();

        // Thread 2 - Generator de avarii (la fiecare 10-20 secunde)
        Thread failureGenerator = new Thread(this::failureGeneratorTask, "FailureGenerator");
        failureGenerator.setDaemon(true);
        failureGenerator.start();

        // Thread 4 - Monitor sistem (verificare periodică)
        Thread systemMonitor = new Thread(this::systemMonitorTask, "SystemMonitor");
        systemMonitor.setDaemon(true);
        systemMonitor.start();

        // Thread 5 - HeartbeatService (PING periodic)
        HeartbeatService heartbeat = new HeartbeatService(connectionManager, logger);
        Thread heartbeatThread = new Thread(heartbeat, "HeartbeatService");
        heartbeatThread.setDaemon(true);
        heartbeatThread.start();

        // Thread 3 - Manager conexiuni (rulează pe thread-ul principal)
        connectionManagerTask();
    }

    /**
     * Thread 1 – Actualizare poziție tren.
     * Rulează la fiecare 1 secundă.
     *
     * EXECUȚIE PARALELĂ: Acest thread rulează SIMULTAN cu Thread 2 (FailureGenerator),
     * Thread 4 (SystemMonitor), HeartbeatService și toate ClientHandler threads.
     *
     * RESURSĂ PROTEJATĂ: trainState.updatePosition() folosește ReentrantLock intern
     * pentru a preveni race conditions cu Thread 2 care poate seta o avarie simultan.
     */
    private void positionUpdaterTask() {
        logger.log("Thread 1 (Actualizare pozitie) pornit");
        int logCounter = 0;
        while (running) {
            try {
                Thread.sleep(200); // 5 tick-uri pe secundă pentru fizică fluidă

                // Actualizează fizica (protejat prin ReentrantLock în TrainState)
                trainState.updatePosition();

                // Creează mesaj UPDATE și broadcast către toate posturile
                String update = MessageProtocol.createUpdate(
                    trainState.getSpeed(), trainState.getPosition(),
                    trainState.getStatus(), trainState.getFailureType(),
                    trainState.getBrakeForce()
                );

                // COMUNICARE DISTRIBUITĂ: broadcast către toate posturile conectate
                connectionManager.broadcast(update);

                // Loghează doar o dată la 5 tick-uri (1 secundă) pentru a nu umple log-ul
                if (++logCounter >= 5) {
                    logger.log("train update: " + trainState.getSnapshot());
                    logCounter = 0;
                }

            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }
    }

    /**
     * Thread 2 – Generator de avarii.
     * Rulează la intervale aleatoare între 10 și 20 secunde.
     *
     * EXECUȚIE PARALELĂ: Rulează SIMULTAN cu Thread 1 (PositionUpdater).
     * Ambele thread-uri accesează TrainState, dar sincronizarea este asigurată
     * prin ReentrantLock din TrainState.
     *
     * PROPAGARE EVENIMENTE CRITICE: La generarea unei avarii:
     *   1. Actualizează starea trenului (thread-safe)
     *   2. Trimite mesaj AVARIE tuturor posturilor (broadcast)
     *   3. Posturile trimit ACK înapoi (confirmare distribuită)
     */
    private void failureGeneratorTask() {
        logger.log("Thread 2 (Generator avarii) pornit");
        Random random = new Random();
        while (running) {
            try {
                // Interval aleator între 10 și 20 secunde
                int delay = 10000 + random.nextInt(10001);
                Thread.sleep(delay);

                // Generează o avarie aleatoare
                String failureType = FAILURE_TYPES[random.nextInt(FAILURE_TYPES.length)];

                logger.log("failure detected: " + failureType);
                trainState.setFailure(failureType);

                // PROPAGARE EVENIMENT CRITIC: broadcast AVARIE către toate posturile
                String avarieMsg = MessageProtocol.createAvarie(
                    failureType, trainState.getSpeed(), trainState.getPosition(),
                    trainState.getBrakeForce()
                );
                connectionManager.broadcast(avarieMsg);

                logger.log("AVARIE trimisa catre toate posturile, se asteapta ACK...");

            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }
    }

    /**
     * Thread 3 – Manager conexiuni.
     * Acceptă conexiuni TCP noi de la posturi și creează un ClientHandler thread pentru fiecare.
     *
     * COMUNICARE DISTRIBUITĂ: ServerSocket pe localhost:5000 acceptă conexiuni
     * de la procese separate (Post1, Post2).
     *
     * EXECUȚIE PARALELĂ: La fiecare conexiune acceptată, se creează un thread nou
     * (ClientHandler) care rulează SIMULTAN cu toate celelalte thread-uri.
     */
    private void connectionManagerTask() {
        logger.log("Thread 3 (Manager conexiuni) pornit - asculta pe portul " + PORT);
        try (ServerSocket serverSocket = new ServerSocket(PORT)) {
            serverSocket.setReuseAddress(true);
            while (running) {
                try {
                    Socket clientSocket = serverSocket.accept();
                    logger.log("Conexiune noua de la " + clientSocket.getInetAddress()
                        + ":" + clientSocket.getPort());

                    /**
                     * EXECUȚIE PARALELĂ: Se creează un thread nou pentru fiecare client.
                     * Toate ClientHandler threads rulează SIMULTAN, fiecare gestionând
                     * comunicarea cu un post separat.
                     */
                    ClientHandler handler = new ClientHandler(
                        clientSocket, trainState, connectionManager, logger, controlLock
                    );
                    connectionManager.addClient(handler);

                    Thread clientThread = new Thread(handler,
                        "ClientHandler-" + clientSocket.getPort());
                    clientThread.setDaemon(true);
                    clientThread.start();

                } catch (IOException e) {
                    if (running) {
                        logger.log("Eroare la acceptarea conexiunii: " + e.getMessage());
                    }
                }
            }
        } catch (IOException e) {
            logger.log("Eroare fatala ServerSocket: " + e.getMessage());
        }
    }

    /**
     * Thread 4 – Monitor sistem.
     * Rulează periodic și verifică starea generală a sistemului.
     *
     * EXECUȚIE PARALELĂ: Rulează SIMULTAN cu toate celelalte thread-uri.
     * Accesul la ConnectionManager este thread-safe prin CopyOnWriteArrayList.
     * Accesul la TrainState este thread-safe prin ReentrantLock.
     */
    private void systemMonitorTask() {
        logger.log("Thread 4 (Monitor sistem) pornit");
        while (running) {
            try {
                Thread.sleep(7000); // Verificare la fiecare 7 secunde

                // Curăță clienții deconectați
                connectionManager.cleanupDisconnected();

                // Loghează statusul complet al sistemului
                logger.log(String.format(
                    "=== STATUS SISTEM === Clienti activi: %d | Posturi: %s | Tren: %s",
                    connectionManager.getClientCount(),
                    connectionManager.getClientNames(),
                    trainState.getSnapshot()
                ));

            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }
    }

    public static void main(String[] args) {
        System.out.println("╔══════════════════════════════════════╗");
        System.out.println("║     TRAIN CONTROL SERVER v1.0        ║");
        System.out.println("║     Port: 5000                       ║");
        System.out.println("╚══════════════════════════════════════╝");
        System.out.println();
        new TrainServer().start();
    }
}
