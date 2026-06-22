import java.util.*;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Clasa ConnectionManager - gestionează lista clienților conectați.
 *
 * EXECUȚIE PARALELĂ: Această clasă este accesată simultan de multiple thread-uri:
 *   - Thread 3 (Manager conexiuni) - adaugă clienți noi via addClient()
 *   - Thread 1 (Actualizare poziție) - broadcast UPDATE via broadcast()
 *   - Thread 2 (Generator avarii) - broadcast AVARIE via broadcast()
 *   - Thread 4 (Monitor sistem) - verifică/elimină clienți via cleanupDisconnected()
 *   - HeartbeatService - broadcast PING via broadcast()
 *
 * SINCRONIZARE: CopyOnWriteArrayList asigură thread-safety pentru
 * iterare concurentă (broadcast) și modificare simultană (add/remove).
 * Aceasta evită ConcurrentModificationException când un thread face broadcast
 * în timp ce altul adaugă/elimină un client.
 */
public class ConnectionManager {
    // Lista thread-safe de clienți conectați
    private final CopyOnWriteArrayList<ClientHandler> clients = new CopyOnWriteArrayList<>();
    private final Logger logger;

    public ConnectionManager(Logger logger) {
        this.logger = logger;
    }

    /** Adaugă un client nou în lista de clienți activi. */
    public void addClient(ClientHandler handler) {
        clients.add(handler);
        logger.log("Client conectat: " + handler.getClientName() + " | Total clienti: " + clients.size());
    }

    /** Elimină un client deconectat din lista de clienți activi. */
    public void removeClient(ClientHandler handler) {
        clients.remove(handler);
        logger.log("Client deconectat: " + handler.getClientName() + " | Total clienti: " + clients.size());
    }

    /**
     * Trimite un mesaj broadcast către toate posturile conectate.
     *
     * SIMULARE REȚEA DISTRIBUITĂ: Se introduce un delay artificial de 200-500ms
     * pentru fiecare client, simulând latența unei rețele distribuite reale.
     * Aceasta demonstrează că mesajele ajung la posturi la momente diferite.
     */
    public void broadcast(String message) {
        for (ClientHandler client : clients) {
            try {
                // Delay artificial pentru simularea latenței rețelei distribuite (20-50ms)
                Thread.sleep(20 + (int) (Math.random() * 30));
                client.sendMessage(message);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }

    /**
     * Verifică și elimină clienții care s-au deconectat.
     * Apelat periodic din Thread 4 (Monitor sistem).
     */
    public void cleanupDisconnected() {
        List<ClientHandler> toRemove = new ArrayList<>();
        for (ClientHandler client : clients) {
            if (!client.isConnected()) {
                toRemove.add(client);
            }
        }
        for (ClientHandler client : toRemove) {
            removeClient(client);
            client.close();
        }
    }

    /** Returnează numărul de clienți conectați. */
    public int getClientCount() {
        return clients.size();
    }

    /** Returnează lista numelor clienților conectați. */
    public List<String> getClientNames() {
        List<String> names = new ArrayList<>();
        for (ClientHandler client : clients) {
            names.add(client.getClientName());
        }
        return names;
    }
}
