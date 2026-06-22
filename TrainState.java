import java.util.concurrent.locks.ReentrantLock;

/**
 * Clasa TrainState - reprezintă starea curentă a trenului.
 * THREAD-SAFE prin utilizarea ReentrantLock.
 *
 * SINCRONIZARE: Toate accesele la câmpurile trenului sunt protejate prin ReentrantLock
 * pentru a evita condițiile de cursă (race conditions) între thread-urile care
 * actualizează poziția, generează avarii sau procesează comenzi de frânare.
 *
 * RESURSE PROTEJATE: speed, position, status, failureType, lastUpdate
 * THREAD-URI CONCURENTE care accesează această clasă:
 *   - Thread 1 (Actualizare poziție) - apelează updatePosition()
 *   - Thread 2 (Generator avarii)    - apelează setFailure()
 *   - ClientHandler threads           - apelează applyBrake(), resetFailure(), getteri
 *   - Thread 4 (Monitor sistem)       - apelează getSnapshot()
 */
public class TrainState {
    private int speed;
    private int position;
    private String status;       // NORMAL / AVARIE
    private String failureType;  // ENGINE_FAILURE, BRAKE_FAILURE, SIGNAL_LOSS, OVERHEAT, NONE
    private int brakeForce;      // Forța de frânare în KN (0-100)
    private long lastUpdate;

    // Stări de input continuu - setate de posturi prin mesaje START/STOP
    private volatile boolean accelerating = false;
    private volatile boolean braking = false;

    // ReentrantLock pentru excludere mutuală la accesul stării trenului
    private final ReentrantLock lock = new ReentrantLock();

    public TrainState() {
        this.speed = 0;
        this.position = 0;
        this.status = "NORMAL";
        this.failureType = "NONE";
        this.brakeForce = 0;
        this.lastUpdate = System.currentTimeMillis();
    }

    /**
     * Actualizează fizica trenului (apelat la fiecare 200ms din Thread 1).
     * THREAD-SAFE: protejat prin ReentrantLock.
     *
     * Tick-rate: 5 ori/sec (200ms) pentru mișcare fluidă a acului.
     * Valorile sunt calibrate per tick:
     *   - W ținut: +2 km/h/tick  (≈10 km/h/sec)
     *   - W eliberat: -1 km/h/tick (≈5 km/h/sec decelerare naturală)
     *   - S ținut: +2 KN/tick forță, -3 km/h/tick viteză
     *   - S eliberat: -1 KN/tick (scădere naturală forță)
     *   - Viteza = 0 → forța de frânare = 0
     */
    public void updatePosition() {
        lock.lock();
        try {
            // Fizica accelerării
            if (accelerating) {
                speed = Math.min(200, speed + 2);
            } else if (speed > 0) {
                // Decelerare naturală prin frecare (W eliberat)
                speed = Math.max(0, speed - 1);
            }

            // Fizica frânării
            if (braking && speed > 0) {
                brakeForce = Math.min(100, brakeForce + 2);
                speed = Math.max(0, speed - 3);
            } else if (!braking && brakeForce > 0) {
                // Forța de frânare scade natural (S eliberat)
                brakeForce = Math.max(0, brakeForce - 1);
            }

            // Dacă viteza e 0, forța de frânare cade la 0
            if (speed == 0) {
                brakeForce = 0;
            }

            // Actualizare poziție bazat pe viteza curentă
            if (speed > 0) {
                position += speed / 10;
            }

            lastUpdate = System.currentTimeMillis();
        } finally {
            lock.unlock();
        }
    }

    /** Setează starea de accelerare (W apăsat/eliberat). */
    public void setAccelerating(boolean value) {
        lock.lock();
        try { this.accelerating = value; } finally { lock.unlock(); }
    }

    /** Setează starea de frânare (S apăsat/eliberat). */
    public void setBraking(boolean value) {
        lock.lock();
        try { this.braking = value; } finally { lock.unlock(); }
    }

    public boolean isAccelerating() {
        lock.lock();
        try { return accelerating; } finally { lock.unlock(); }
    }

    public boolean isBraking() {
        lock.lock();
        try { return braking; } finally { lock.unlock(); }
    }

    /**
     * Setează o avarie pe tren.
     * THREAD-SAFE: protejat prin ReentrantLock - apelat din Thread 2 (FailureGenerator).
     */
    public void setFailure(String type) {
        lock.lock();
        try {
            this.status = "AVARIE";
            this.failureType = type;
            this.speed = Math.max(0, speed - 30);
            this.lastUpdate = System.currentTimeMillis();
        } finally {
            lock.unlock();
        }
    }

    /**
     * Resetează avaria și restabilește viteza normală.
     * THREAD-SAFE: protejat prin ReentrantLock.
     */
    public void resetFailure() {
        lock.lock();
        try {
            this.status = "NORMAL";
            this.failureType = "NONE";
            this.speed = 0;
            this.brakeForce = 0;
            this.lastUpdate = System.currentTimeMillis();
        } finally {
            lock.unlock();
        }
    }

    // Getteri thread-safe - fiecare achiziționează lock-ul

    public int getSpeed() {
        lock.lock();
        try { return speed; } finally { lock.unlock(); }
    }

    public int getPosition() {
        lock.lock();
        try { return position; } finally { lock.unlock(); }
    }

    public String getStatus() {
        lock.lock();
        try { return status; } finally { lock.unlock(); }
    }

    public String getFailureType() {
        lock.lock();
        try { return failureType; } finally { lock.unlock(); }
    }

    public int getBrakeForce() {
        lock.lock();
        try { return brakeForce; } finally { lock.unlock(); }
    }

    public long getLastUpdate() {
        lock.lock();
        try { return lastUpdate; } finally { lock.unlock(); }
    }

    /**
     * Obține un snapshot complet al stării (atomic - toate câmpurile citite sub același lock).
     */
    public String getSnapshot() {
        lock.lock();
        try {
            return String.format("Speed=%d, Position=%d, Status=%s, Failure=%s, BrakeForce=%d",
                speed, position, status, failureType, brakeForce);
        } finally {
            lock.unlock();
        }
    }
}
