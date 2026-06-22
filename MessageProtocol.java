import java.util.*;
import java.util.regex.*;

/**
 * Clasa MessageProtocol - gestionează crearea și parsarea mesajelor JSON.
 * Implementează protocolul de comunicare între server și posturi.
 *
 * Tipuri de mesaje suportate:
 *   UPDATE   - trimis periodic de server cu starea trenului
 *   AVARIE   - anunță apariția unei probleme
 *   FRANARE  - trimis de un post către server pentru frânare
 *   RESET    - resetarea avariei
 *   ACK      - confirmare primire mesaj
 *   CONNECT  - mesaj de conectare inițială
 *   PING     - verificare conexiune
 *   PONG     - răspuns la PING
 *
 * COMUNICARE DISTRIBUITĂ: Mesajele JSON sunt transmise prin TCP sockets
 * între procese separate (TrainServer, Post1, Post2).
 */
public class MessageProtocol {

    /** Creează un mesaj JSON de tip UPDATE cu starea completă a trenului. */
    public static String createUpdate(int speed, int position, String status, String failureType, int brakeForce) {
        return String.format(
            "{\"type\":\"UPDATE\",\"speed\":%d,\"position\":%d,\"status\":\"%s\",\"failureType\":\"%s\",\"brakeForce\":%d,\"timestamp\":%d}",
            speed, position, status, failureType, brakeForce, System.currentTimeMillis()
        );
    }

    /** Creează un mesaj JSON de tip AVARIE. */
    public static String createAvarie(String failureType, int speed, int position, int brakeForce) {
        return String.format(
            "{\"type\":\"AVARIE\",\"failureType\":\"%s\",\"speed\":%d,\"position\":%d,\"brakeForce\":%d,\"timestamp\":%d}",
            failureType, speed, position, brakeForce, System.currentTimeMillis()
        );
    }

    /** Creează un mesaj JSON de tip ACCELERARE_START (W apăsat). */
    public static String createAccelerareStart(String postName) {
        return String.format(
            "{\"type\":\"ACCELERARE_START\",\"source\":\"%s\",\"timestamp\":%d}",
            postName, System.currentTimeMillis()
        );
    }

    /** Creează un mesaj JSON de tip ACCELERARE_STOP (W eliberat). */
    public static String createAccelerareStop(String postName) {
        return String.format(
            "{\"type\":\"ACCELERARE_STOP\",\"source\":\"%s\",\"timestamp\":%d}",
            postName, System.currentTimeMillis()
        );
    }

    /** Creează un mesaj JSON de tip FRANARE_START (S apăsat). */
    public static String createFranareStart(String postName) {
        return String.format(
            "{\"type\":\"FRANARE_START\",\"source\":\"%s\",\"timestamp\":%d}",
            postName, System.currentTimeMillis()
        );
    }

    /** Creează un mesaj JSON de tip FRANARE_STOP (S eliberat). */
    public static String createFranareStop(String postName) {
        return String.format(
            "{\"type\":\"FRANARE_STOP\",\"source\":\"%s\",\"timestamp\":%d}",
            postName, System.currentTimeMillis()
        );
    }

    /** Creează un mesaj JSON de tip RESET (resetare avarie de la un post). */
    public static String createReset(String postName) {
        return String.format(
            "{\"type\":\"RESET\",\"source\":\"%s\",\"timestamp\":%d}",
            postName, System.currentTimeMillis()
        );
    }

    /**
     * Creează un mesaj JSON de tip ACK (confirmare primire).
     * CONFIRMARE MESAJE: Parte din mecanismul de consistență a stării distribuite.
     */
    public static String createAck(String source, String originalType) {
        return String.format(
            "{\"type\":\"ACK\",\"source\":\"%s\",\"originalType\":\"%s\",\"timestamp\":%d}",
            source, originalType, System.currentTimeMillis()
        );
    }

    /** Creează un mesaj JSON de tip CONNECT (conectare inițială a unui post). */
    public static String createConnect(String postName) {
        return String.format(
            "{\"type\":\"CONNECT\",\"source\":\"%s\",\"timestamp\":%d}",
            postName, System.currentTimeMillis()
        );
    }

    /** Creează un mesaj JSON de tip PING. */
    public static String createPing() {
        return String.format("{\"type\":\"PING\",\"timestamp\":%d}", System.currentTimeMillis());
    }

    /** Creează un mesaj JSON de tip PONG. */
    public static String createPong(String source) {
        return String.format(
            "{\"type\":\"PONG\",\"source\":\"%s\",\"timestamp\":%d}",
            source, System.currentTimeMillis()
        );
    }

    /**
     * Parsează un mesaj JSON într-un Map<String, String>.
     * Parser simplu pentru obiecte JSON plate (fără obiecte imbricate).
     *
     * Suportă valori de tip String ("...") și numerice.
     */
    public static Map<String, String> parse(String json) {
        Map<String, String> result = new HashMap<>();
        if (json == null || json.isEmpty()) return result;

        // Regex pentru extragere perechi cheie-valoare din JSON simplu
        Pattern pattern = Pattern.compile("\"(\\w+)\"\\s*:\\s*(?:\"([^\"]*?)\"|([-\\d.]+))");
        Matcher matcher = pattern.matcher(json);

        while (matcher.find()) {
            String key = matcher.group(1);
            String value = matcher.group(2) != null ? matcher.group(2) : matcher.group(3);
            result.put(key, value);
        }

        return result;
    }

    /** Extrage tipul mesajului dintr-un JSON. */
    public static String getType(String json) {
        Map<String, String> parsed = parse(json);
        return parsed.getOrDefault("type", "UNKNOWN");
    }
}
