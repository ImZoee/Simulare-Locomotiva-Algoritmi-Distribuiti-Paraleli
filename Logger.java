import java.io.*;
import java.text.SimpleDateFormat;
import java.util.Date;

/**
 * Clasa Logger - loghează evenimentele în fișier (log.txt) și consolă.
 *
 * THREAD-SAFE: Metoda log() este synchronized pentru a preveni scrierea simultană
 * din mai multe thread-uri.
 *
 * THREAD-URI CONCURENTE care folosesc Logger-ul:
 *   - Thread 1 (Actualizare poziție)  - loghează "train update"
 *   - Thread 2 (Generator avarii)     - loghează "failure detected"
 *   - Thread 3 (Manager conexiuni)    - loghează "client connected"
 *   - Thread 4 (Monitor sistem)       - loghează statusul sistemului
 *   - ClientHandler threads            - loghează comenzi și ACK-uri
 *   - HeartbeatService                 - loghează activitatea heartbeat
 *
 * RESURSĂ PROTEJATĂ: Fișierul de log și System.out sunt protejate prin synchronized.
 */
public class Logger {
    private final String logFile;
    private final String prefix;
    private final SimpleDateFormat sdf = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS");

    public Logger(String logFile, String prefix) {
        this.logFile = logFile;
        this.prefix = prefix;
    }

    /**
     * Loghează un eveniment cu timestamp.
     * SINCRONIZARE: Metoda synchronized previne scrierea concurentă în fișier
     * din thread-uri diferite, evitând coruperea datelor din log.
     */
    public synchronized void log(String event) {
        String timestamp = sdf.format(new Date());
        String message = String.format("[%s] [%s] %s", timestamp, prefix, event);

        // Afișare în consolă
        System.out.println(message);

        // Scriere în fișier
        try (FileWriter fw = new FileWriter(logFile, true);
             PrintWriter pw = new PrintWriter(fw)) {
            pw.println(message);
        } catch (IOException e) {
            System.err.println("Eroare la scrierea în log: " + e.getMessage());
        }
    }
}
