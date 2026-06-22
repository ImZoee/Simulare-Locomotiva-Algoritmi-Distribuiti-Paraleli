/**
 * Clasa HeartbeatService - verifică periodic conexiunile active prin PING/PONG.
 *
 * EXECUȚIE PARALELĂ: Rulează ca thread separat, simultan cu:
 *   - Thread 1 (Actualizare poziție)
 *   - Thread 2 (Generator avarii)
 *   - Thread 3 (Manager conexiuni)
 *   - Thread 4 (Monitor sistem)
 *   - ClientHandler threads
 *
 * COMUNICARE DISTRIBUITĂ: Trimite mesaje PING prin broadcast către
 * toate posturile conectate. Posturile răspund cu PONG.
 */
public class HeartbeatService implements Runnable {
    private final ConnectionManager connectionManager;
    private final Logger logger;
    private volatile boolean running = true;

    public HeartbeatService(ConnectionManager connectionManager, Logger logger) {
        this.connectionManager = connectionManager;
        this.logger = logger;
    }

    @Override
    public void run() {
        logger.log("HeartbeatService pornit - PING la fiecare 5 secunde");
        while (running) {
            try {
                Thread.sleep(5000); // Trimite PING la fiecare 5 secunde
                if (connectionManager.getClientCount() > 0) {
                    String ping = MessageProtocol.createPing();
                    connectionManager.broadcast(ping);
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }
    }

    public void stop() {
        running = false;
    }
}
