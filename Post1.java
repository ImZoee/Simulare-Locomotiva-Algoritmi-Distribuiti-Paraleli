import javax.swing.*;
import javax.swing.border.*;
import java.awt.*;
import java.io.*;
import java.net.*;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Post1 (Postul 1) - Aplicație GUI Java Swing profesională cu ceasuri analogice
 * pentru monitorizarea și controlul trenului.
 *
 * ═══════════════════════════════════════════════════════════════════
 * EXECUȚIE PARALELĂ - Thread-uri active simultan în Post1:
 * ═══════════════════════════════════════════════════════════════════
 *   Thread 1 - UI Thread (EDT):       Gestionează interfața grafică Swing
 *   Thread 2 - Network Listener:      Ascultă mesaje de la server
 *   Thread 3 - Heartbeat Thread:      Trimite PING periodic către server
 *   Thread 4 - Clock Thread:          Actualizează ceasul în timp real
 *
 * ═══════════════════════════════════════════════════════════════════
 * COMUNICARE DISTRIBUITĂ:
 * ═══════════════════════════════════════════════════════════════════
 *   - Se conectează la TrainServer prin TCP socket (localhost:5000)
 *   - Primește UPDATE, AVARIE, ACK, PING de la server
 *   - Trimite FRANARE, RESET, ACK, CONNECT, PONG către server
 *   - Reconectare automată la fiecare 3 secunde dacă se pierde conexiunea
 *
 * ═══════════════════════════════════════════════════════════════════
 * SINCRONIZARE:
 * ═══════════════════════════════════════════════════════════════════
 *   - SwingUtilities.invokeLater() pentru actualizări UI din thread-uri non-EDT
 *   - volatile pe connected și running pentru vizibilitate între thread-uri
 *   - AtomicInteger pentru contorul de mesaje (thread-safe fără lock)
 */
public class Post1 extends JFrame {
    private static final String POST_NAME = "Postul1";
    private static final String SERVER_HOST = "localhost";
    private static final int SERVER_PORT = 5000;

    // Culori temă dark profesională
    private static final Color BG_DARK = new Color(25, 25, 30);
    private static final Color PANEL_BG = new Color(32, 33, 38);
    private static final Color BORDER_COLOR = new Color(55, 56, 62);
    private static final Color TEXT_PRIMARY = new Color(220, 220, 230);
    private static final Color TEXT_SECONDARY = new Color(140, 140, 155);
    private static final Color ACCENT_GREEN = new Color(0, 220, 100);
    private static final Color ACCENT_RED = new Color(255, 50, 60);
    private static final Color ACCENT_YELLOW = new Color(255, 200, 0);
    private static final Color ACCENT_ORANGE = new Color(255, 140, 0);
    private static final Color ACCENT_BLUE = new Color(60, 140, 255);

    // Ceasuri analogice
    private GaugePanel speedGauge;
    private GaugePanel brakeGauge;

    // Panouri indicatori
    private JLabel positionValueLabel, statusValueLabel, failureValueLabel;
    private JPanel statusLed;
    private JLabel connectionLabel;
    private JPanel connectionLed;
    private JLabel clockLabel;
    private JLabel msgCountLabel;

    // Butoane control
    private JButton brakeButton, resetButton, accelButton;

    // Jurnal evenimente
    private JTextArea eventLog;

    // Stare rețea - volatile pentru vizibilitate între thread-uri
    private Socket socket;
    private PrintWriter out;
    private BufferedReader in;
    private volatile boolean connected = false;
    private volatile boolean running = true;

    // Contor mesaje - AtomicInteger pentru thread-safety fără lock
    private final AtomicInteger messageCount = new AtomicInteger(0);

    private Logger logger;

    public Post1() {
        logger = new Logger("post1_log.txt", POST_NAME);
        initUI();

        /**
         * EXECUȚIE PARALELĂ: Thread-ul de conectare la server și thread-ul clock
         * rulează SIMULTAN cu UI Thread (EDT).
         */
        Thread networkThread = new Thread(this::connectToServer, "NetworkConnect-" + POST_NAME);
        networkThread.setDaemon(true);
        networkThread.start();

        Thread clockThread = new Thread(this::clockTask, "Clock-" + POST_NAME);
        clockThread.setDaemon(true);
        clockThread.start();
    }

    /** Inițializează interfața grafică dark profesională. */
    private void initUI() {
        setTitle(POST_NAME + " \u2014 Train Control Dashboard");
        setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        setSize(950, 780);
        setLocationRelativeTo(null);
        getContentPane().setBackground(BG_DARK);

        JPanel mainPanel = new JPanel(new BorderLayout(0, 0));
        mainPanel.setBackground(BG_DARK);
        mainPanel.setBorder(BorderFactory.createEmptyBorder(5, 8, 8, 8));

        // ═══ Header Bar ═══
        mainPanel.add(createHeaderBar(), BorderLayout.NORTH);

        // ═══ Center: Gauges + Info ═══
        JPanel centerPanel = new JPanel(new BorderLayout(6, 6));
        centerPanel.setOpaque(false);

        // Panel cu cele 2 ceasuri
        JPanel gaugesPanel = createGaugesPanel();
        centerPanel.add(gaugesPanel, BorderLayout.NORTH);

        // Status indicators sub ceasuri
        JPanel indicatorsPanel = createIndicatorsPanel();
        centerPanel.add(indicatorsPanel, BorderLayout.CENTER);

        mainPanel.add(centerPanel, BorderLayout.CENTER);

        // ═══ Bottom: Control + Log ═══
        JPanel bottomPanel = new JPanel(new BorderLayout(6, 0));
        bottomPanel.setOpaque(false);

        bottomPanel.add(createControlPanel(), BorderLayout.NORTH);
        bottomPanel.add(createLogPanel(), BorderLayout.CENTER);

        mainPanel.add(bottomPanel, BorderLayout.SOUTH);

        add(mainPanel);

        // Key bindings: W press/release = accelerare, S press/release = frânare
        InputMap im = getRootPane().getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW);
        ActionMap am = getRootPane().getActionMap();

        im.put(KeyStroke.getKeyStroke("pressed W"), "accelStart");
        im.put(KeyStroke.getKeyStroke("released W"), "accelStop");
        im.put(KeyStroke.getKeyStroke("pressed S"), "brakeStart");
        im.put(KeyStroke.getKeyStroke("released S"), "brakeStop");

        am.put("accelStart", new AbstractAction() {
            public void actionPerformed(java.awt.event.ActionEvent e) { sendAccelStart(); }
        });
        am.put("accelStop", new AbstractAction() {
            public void actionPerformed(java.awt.event.ActionEvent e) { sendAccelStop(); }
        });
        am.put("brakeStart", new AbstractAction() {
            public void actionPerformed(java.awt.event.ActionEvent e) { sendBrakeStart(); }
        });
        am.put("brakeStop", new AbstractAction() {
            public void actionPerformed(java.awt.event.ActionEvent e) { sendBrakeStop(); }
        });

        setVisible(true);
    }

    /** Creează bara de header cu titlu, ceas și status conexiune. */
    private JPanel createHeaderBar() {
        JPanel header = new JPanel(new BorderLayout());
        header.setBackground(new Color(18, 18, 22));
        header.setBorder(BorderFactory.createCompoundBorder(
            BorderFactory.createMatteBorder(0, 0, 2, 0, ACCENT_BLUE),
            BorderFactory.createEmptyBorder(8, 15, 8, 15)
        ));

        // Titlu stânga
        JLabel title = new JLabel("\u25C6  " + POST_NAME.toUpperCase() + "  \u2014  TRAIN CONTROL DASHBOARD");
        title.setFont(new Font("Consolas", Font.BOLD, 15));
        title.setForeground(ACCENT_BLUE);
        header.add(title, BorderLayout.WEST);

        // Ceas + conexiune + contor dreapta
        JPanel rightPanel = new JPanel(new FlowLayout(FlowLayout.RIGHT, 15, 0));
        rightPanel.setOpaque(false);

        msgCountLabel = new JLabel("MSG: 0");
        msgCountLabel.setFont(new Font("Consolas", Font.PLAIN, 12));
        msgCountLabel.setForeground(TEXT_SECONDARY);
        rightPanel.add(msgCountLabel);

        // LED conexiune
        connectionLed = new JPanel() {
            @Override
            protected void paintComponent(Graphics g) {
                super.paintComponent(g);
                Graphics2D g2 = (Graphics2D) g;
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                Color c = getBackground();
                // Glow effect
                g2.setColor(new Color(c.getRed(), c.getGreen(), c.getBlue(), 50));
                g2.fillOval(-2, -2, 16, 16);
                g2.setColor(c);
                g2.fillOval(1, 1, 10, 10);
                g2.setColor(c.brighter());
                g2.fillOval(3, 3, 4, 4);
            }
        };
        connectionLed.setPreferredSize(new Dimension(12, 12));
        connectionLed.setOpaque(false);
        connectionLed.setBackground(ACCENT_RED);
        rightPanel.add(connectionLed);

        connectionLabel = new JLabel("DISCONNECTED");
        connectionLabel.setFont(new Font("Consolas", Font.BOLD, 12));
        connectionLabel.setForeground(ACCENT_RED);
        rightPanel.add(connectionLabel);

        JLabel sep = new JLabel("  \u2502  ");
        sep.setForeground(BORDER_COLOR);
        rightPanel.add(sep);

        clockLabel = new JLabel("--:--:--");
        clockLabel.setFont(new Font("Consolas", Font.BOLD, 13));
        clockLabel.setForeground(TEXT_PRIMARY);
        rightPanel.add(clockLabel);

        header.add(rightPanel, BorderLayout.EAST);
        return header;
    }

    /** Creează panoul cu cele două ceasuri analogice. */
    private JPanel createGaugesPanel() {
        JPanel panel = new JPanel(new GridLayout(1, 2, 10, 0));
        panel.setOpaque(false);
        panel.setPreferredSize(new Dimension(900, 320));

        // Ceasul de viteză (0-200 km/h)
        JPanel speedPanel = createDarkBorderedPanel("VITEZ\u0102");
        speedGauge = new GaugePanel("SPEED", "km/h", 0, 200);
        speedGauge.setZones(0.5, 0.75); // verde 0-100, galben 100-150, roșu 150-200
        speedGauge.setPreferredSize(new Dimension(280, 280));
        speedPanel.add(speedGauge, BorderLayout.CENTER);
        panel.add(speedPanel);

        // Ceasul de forță de frânare (0-100 KN)
        JPanel brakePanel = createDarkBorderedPanel("FOR\u021A\u0102 FR\u00C2NARE");
        brakeGauge = new GaugePanel("BRAKE", "KN", 0, 100);
        brakeGauge.setZones(0.4, 0.7); // verde 0-40, galben 40-70, roșu 70-100
        brakeGauge.setPreferredSize(new Dimension(280, 280));
        brakePanel.add(brakeGauge, BorderLayout.CENTER);
        panel.add(brakePanel);

        return panel;
    }

    /** Creează panoul de indicatori sub ceasuri. */
    private JPanel createIndicatorsPanel() {
        JPanel panel = new JPanel(new GridLayout(1, 3, 8, 0));
        panel.setOpaque(false);
        panel.setPreferredSize(new Dimension(900, 72));

        // Poziție
        JPanel posPanel = createDarkBorderedPanel("POZI\u021AIE");
        positionValueLabel = createLcdLabel("0 m");
        posPanel.add(positionValueLabel, BorderLayout.CENTER);
        panel.add(posPanel);

        // Status
        JPanel statPanel = createDarkBorderedPanel("STATUS TREN");
        JPanel statInner = new JPanel(new FlowLayout(FlowLayout.CENTER, 8, 2));
        statInner.setOpaque(false);
        statusLed = new JPanel() {
            @Override
            protected void paintComponent(Graphics g) {
                super.paintComponent(g);
                Graphics2D g2 = (Graphics2D) g;
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                Color c = getBackground();
                g2.setColor(new Color(c.getRed(), c.getGreen(), c.getBlue(), 60));
                g2.fillOval(-3, -3, 22, 22);
                g2.setColor(c);
                g2.fillOval(1, 1, 14, 14);
                g2.setColor(c.brighter());
                g2.fillOval(4, 4, 6, 6);
            }
        };
        statusLed.setPreferredSize(new Dimension(16, 16));
        statusLed.setOpaque(false);
        statusLed.setBackground(ACCENT_GREEN);
        statInner.add(statusLed);
        statusValueLabel = new JLabel("NORMAL");
        statusValueLabel.setFont(new Font("Consolas", Font.BOLD, 16));
        statusValueLabel.setForeground(ACCENT_GREEN);
        statInner.add(statusValueLabel);
        statPanel.add(statInner, BorderLayout.CENTER);
        panel.add(statPanel);

        // Tip avarie
        JPanel failPanel = createDarkBorderedPanel("TIP AVARIE");
        failureValueLabel = createLcdLabel("NONE");
        failureValueLabel.setForeground(TEXT_SECONDARY);
        failPanel.add(failureValueLabel, BorderLayout.CENTER);
        panel.add(failPanel);

        return panel;
    }

    /** Creează panoul de control cu butoane industriale. */
    private JPanel createControlPanel() {
        JPanel wrapper = createDarkBorderedPanel("CONTROL TREN  \u2502  W = Accelerare  \u2502  S = Fr\u00e2nare");
        wrapper.setPreferredSize(new Dimension(900, 62));

        JPanel btnPanel = new JPanel(new FlowLayout(FlowLayout.CENTER, 15, 4));
        btnPanel.setOpaque(false);

        JButton accelButton = createDarkButton("\u25B2  ACCELERARE [W]", new Color(0, 100, 180), new Color(30, 140, 255));
        accelButton.setEnabled(false);
        accelButton.addActionListener(e -> { sendAccelStart(); new Timer(200, t -> { sendAccelStop(); ((Timer)t.getSource()).stop(); }).start(); });
        btnPanel.add(accelButton);

        brakeButton = createDarkButton("\u25BC  FR\u00C2NARE [S]", new Color(200, 80, 0), new Color(255, 120, 20));
        brakeButton.setEnabled(false);
        brakeButton.addActionListener(e -> { sendBrakeStart(); new Timer(200, t -> { sendBrakeStop(); ((Timer)t.getSource()).stop(); }).start(); });
        btnPanel.add(brakeButton);

        resetButton = createDarkButton("\u21BA  RESET AVARIE", new Color(0, 120, 60), new Color(0, 200, 100));
        resetButton.setEnabled(false);
        resetButton.addActionListener(e -> sendResetCommand());
        btnPanel.add(resetButton);

        // Store accelButton ref for enable/disable
        this.accelButton = accelButton;

        wrapper.add(btnPanel, BorderLayout.CENTER);
        return wrapper;
    }

    /** Creează panoul de jurnal. */
    private JPanel createLogPanel() {
        JPanel wrapper = createDarkBorderedPanel("JURNAL EVENIMENTE");
        wrapper.setPreferredSize(new Dimension(900, 200));

        eventLog = new JTextArea();
        eventLog.setEditable(false);
        eventLog.setFont(new Font("Consolas", Font.PLAIN, 11));
        eventLog.setBackground(new Color(15, 15, 18));
        eventLog.setForeground(new Color(0, 220, 120));
        eventLog.setCaretColor(ACCENT_GREEN);
        eventLog.setBorder(BorderFactory.createEmptyBorder(5, 8, 5, 8));

        JScrollPane scrollPane = new JScrollPane(eventLog);
        scrollPane.setBorder(BorderFactory.createLineBorder(BORDER_COLOR));
        scrollPane.getVerticalScrollBar().setBackground(PANEL_BG);

        wrapper.add(scrollPane, BorderLayout.CENTER);
        return wrapper;
    }

    // ─── Utilitare UI ───

    private JPanel createDarkBorderedPanel(String title) {
        JPanel panel = new JPanel(new BorderLayout(4, 2));
        panel.setBackground(PANEL_BG);
        panel.setBorder(BorderFactory.createCompoundBorder(
            BorderFactory.createLineBorder(BORDER_COLOR, 1),
            BorderFactory.createEmptyBorder(4, 6, 4, 6)
        ));

        JLabel titleLabel = new JLabel(title, SwingConstants.CENTER);
        titleLabel.setFont(new Font("Consolas", Font.BOLD, 11));
        titleLabel.setForeground(TEXT_SECONDARY);
        titleLabel.setBorder(BorderFactory.createMatteBorder(0, 0, 1, 0, BORDER_COLOR));
        panel.add(titleLabel, BorderLayout.NORTH);

        return panel;
    }

    private JLabel createLcdLabel(String text) {
        JLabel label = new JLabel(text, SwingConstants.CENTER);
        label.setFont(new Font("Consolas", Font.BOLD, 18));
        label.setForeground(LCD_GREEN());
        return label;
    }

    private Color LCD_GREEN() { return new Color(0, 255, 140); }

    private JButton createDarkButton(String text, Color bg, Color hoverBg) {
        JButton btn = new JButton(text) {
            private boolean hover = false;
            {
                addMouseListener(new java.awt.event.MouseAdapter() {
                    public void mouseEntered(java.awt.event.MouseEvent e) { hover = true; repaint(); }
                    public void mouseExited(java.awt.event.MouseEvent e) { hover = false; repaint(); }
                });
            }
            @Override
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D) g;
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                Color c = isEnabled() ? (hover ? hoverBg : bg) : new Color(60, 60, 68);
                g2.setColor(c);
                g2.fillRoundRect(0, 0, getWidth(), getHeight(), 10, 10);
                g2.setColor(c.brighter());
                g2.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 10, 10);

                g2.setFont(getFont());
                FontMetrics fm = g2.getFontMetrics();
                g2.setColor(isEnabled() ? Color.WHITE : new Color(100, 100, 110));
                g2.drawString(getText(),
                    (getWidth() - fm.stringWidth(getText())) / 2,
                    (getHeight() + fm.getAscent() - fm.getDescent()) / 2);
            }
        };
        btn.setFont(new Font("Arial", Font.BOLD, 14));
        btn.setPreferredSize(new Dimension(220, 38));
        btn.setContentAreaFilled(false);
        btn.setBorderPainted(false);
        btn.setFocusPainted(false);
        btn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        return btn;
    }

    // ─── Logică rețea (identică funcțional cu versiunea anterioară) ───

    /**
     * Conectare la server cu reconectare automată.
     * COMUNICARE DISTRIBUITĂ: TCP socket către TrainServer (proces separat).
     * RECONECTARE AUTOMATĂ: la fiecare 3 secunde.
     */
    private void connectToServer() {
        while (running) {
            try {
                updateConnectionStatus("RECONNECTING");
                logger.log("Incercare conectare la " + SERVER_HOST + ":" + SERVER_PORT);

                socket = new Socket(SERVER_HOST, SERVER_PORT);
                out = new PrintWriter(socket.getOutputStream(), true);
                in = new BufferedReader(new InputStreamReader(socket.getInputStream()));

                connected = true;
                updateConnectionStatus("CONNECTED");
                logger.log("client connected la server");

                out.println(MessageProtocol.createConnect(POST_NAME));

                SwingUtilities.invokeLater(() -> {
                    brakeButton.setEnabled(true);
                    resetButton.setEnabled(true);
                    accelButton.setEnabled(true);
                });

                /**
                 * EXECUȚIE PARALELĂ: Heartbeat Thread pornește și rulează SIMULTAN
                 * cu Network Listener Thread și UI Thread.
                 */
                Thread heartbeatThread = new Thread(this::heartbeatTask, "Heartbeat-" + POST_NAME);
                heartbeatThread.setDaemon(true);
                heartbeatThread.start();

                listenForMessages();

            } catch (IOException e) {
                connected = false;
                updateConnectionStatus("DISCONNECTED");
                logger.log("client disconnected: " + e.getMessage());

                SwingUtilities.invokeLater(() -> {
                    brakeButton.setEnabled(false);
                    resetButton.setEnabled(false);
                    accelButton.setEnabled(false);
                });

                addEventToLog("Conexiune pierduta. Reconectare in 3 secunde...");
                try { Thread.sleep(3000); }
                catch (InterruptedException ie) { Thread.currentThread().interrupt(); break; }
            }
        }
    }

    /**
     * Network Listener Thread - ascultă mesaje de la server.
     * EXECUȚIE PARALELĂ: Rulează pe un thread separat de EDT.
     * Actualizează UI DOAR prin SwingUtilities.invokeLater().
     */
    private void listenForMessages() throws IOException {
        String line;
        while (connected && (line = in.readLine()) != null) {
            messageCount.incrementAndGet();
            Map<String, String> msg = MessageProtocol.parse(line);
            String type = msg.getOrDefault("type", "UNKNOWN");

            switch (type) {
                case "UPDATE": handleUpdate(msg); break;
                case "AVARIE": handleAvarie(msg); break;
                case "ACK":    handleAck(msg);    break;
                case "PING":
                    if (out != null) out.println(MessageProtocol.createPong(POST_NAME));
                    break;
                case "PONG": break;
                default: addEventToLog("Mesaj necunoscut: " + type);
            }

            // Actualizare contor mesaje pe EDT
            final int count = messageCount.get();
            SwingUtilities.invokeLater(() -> msgCountLabel.setText("MSG: " + count));
        }
    }

    /**
     * Procesează UPDATE - actualizează ceasurile și indicatorii.
     * SINCRONIZARE CU UI: SwingUtilities.invokeLater() transferă pe EDT.
     */
    private void handleUpdate(Map<String, String> msg) {
        String speed = msg.getOrDefault("speed", "0");
        String position = msg.getOrDefault("position", "0");
        String status = msg.getOrDefault("status", "NORMAL");
        String failureType = msg.getOrDefault("failureType", "NONE");
        String brakeForce = msg.getOrDefault("brakeForce", "0");

        SwingUtilities.invokeLater(() -> {
            // Actualizare ceasuri analogice
            try {
                speedGauge.setValue(Double.parseDouble(speed));
                brakeGauge.setValue(Double.parseDouble(brakeForce));
            } catch (NumberFormatException ignored) {}

            positionValueLabel.setText(position + " m");

            // Status cu LED colorat
            if ("AVARIE".equals(status)) {
                statusValueLabel.setText("AVARIE");
                statusValueLabel.setForeground(ACCENT_RED);
                statusLed.setBackground(ACCENT_RED);
                failureValueLabel.setText(failureType);
                failureValueLabel.setForeground(ACCENT_RED);
            } else {
                statusValueLabel.setText("NORMAL");
                statusValueLabel.setForeground(ACCENT_GREEN);
                statusLed.setBackground(ACCENT_GREEN);
                failureValueLabel.setText("NONE");
                failureValueLabel.setForeground(TEXT_SECONDARY);
            }
            statusLed.repaint();
        });

        logger.log("train update: Speed=" + speed + " Position=" + position
            + " Status=" + status + " BrakeForce=" + brakeForce);
    }

    /**
     * Procesează AVARIE - propagare evenimente critice cu ACK.
     */
    private void handleAvarie(Map<String, String> msg) {
        String failureType = msg.getOrDefault("failureType", "UNKNOWN");
        String brakeForce = msg.getOrDefault("brakeForce", "0");

        SwingUtilities.invokeLater(() -> {
            statusValueLabel.setText("AVARIE");
            statusValueLabel.setForeground(ACCENT_RED);
            statusLed.setBackground(ACCENT_RED);
            statusLed.repaint();
            failureValueLabel.setText(failureType);
            failureValueLabel.setForeground(ACCENT_RED);
            try { brakeGauge.setValue(Double.parseDouble(brakeForce)); }
            catch (NumberFormatException ignored) {}
        });

        addEventToLog("\u26A0 AVARIE DETECTATA: " + failureType);
        logger.log("failure detected: " + failureType);

        if (out != null) {
            out.println(MessageProtocol.createAck(POST_NAME, "AVARIE"));
            logger.log("ack received trimis pentru AVARIE");
        }
    }

    private void handleAck(Map<String, String> msg) {
        String origType = msg.getOrDefault("originalType", "");
        addEventToLog("\u2713 ACK primit de la server pentru: " + origType);
        logger.log("ack received de la server pentru " + origType);
    }

    // Evitare trimiteri duplicate la key repeat
    private volatile boolean wPressed = false;
    private volatile boolean sPressed = false;

    private void sendAccelStart() {
        if (!wPressed && connected && out != null) {
            wPressed = true;
            out.println(MessageProtocol.createAccelerareStart(POST_NAME));
            addEventToLog("\u25B2 W ap\u0103sat \u2014 ACCELERARE");
            logger.log("accelerate START trimis");
        }
    }

    private void sendAccelStop() {
        if (wPressed && connected && out != null) {
            wPressed = false;
            out.println(MessageProtocol.createAccelerareStop(POST_NAME));
            addEventToLog("\u25BD W eliberat \u2014 decelerare natural\u0103");
            logger.log("accelerate STOP trimis");
        }
    }

    private void sendBrakeStart() {
        if (!sPressed && connected && out != null) {
            sPressed = true;
            out.println(MessageProtocol.createFranareStart(POST_NAME));
            addEventToLog("\u25BC S ap\u0103sat \u2014 FR\u00C2NARE");
            logger.log("brake START trimis");
        }
    }

    private void sendBrakeStop() {
        if (sPressed && connected && out != null) {
            sPressed = false;
            out.println(MessageProtocol.createFranareStop(POST_NAME));
            addEventToLog("\u25BD S eliberat \u2014 for\u021B\u0103 fr\u00E2nare scade");
            logger.log("brake STOP trimis");
        }
    }

    private void sendResetCommand() {
        if (connected && out != null) {
            out.println(MessageProtocol.createReset(POST_NAME));
            addEventToLog("\u25B6 Comanda RESET AVARIE trimisa");
            logger.log("reset command trimis");
        }
    }

    /**
     * Heartbeat Thread - PING periodic.
     * EXECUȚIE PARALELĂ: Rulează SIMULTAN cu Network Listener și UI Thread.
     */
    private void heartbeatTask() {
        logger.log("Heartbeat thread pornit");
        while (connected && running) {
            try {
                Thread.sleep(5000);
                if (connected && out != null) out.println(MessageProtocol.createPing());
            } catch (InterruptedException e) { Thread.currentThread().interrupt(); break; }
        }
    }

    /**
     * Clock Thread - actualizează ceasul din header la fiecare secundă.
     * EXECUȚIE PARALELĂ: Thread separat care rulează SIMULTAN cu restul.
     */
    private void clockTask() {
        SimpleDateFormat sdf = new SimpleDateFormat("HH:mm:ss");
        while (running) {
            try {
                String time = sdf.format(new Date());
                SwingUtilities.invokeLater(() -> clockLabel.setText(time));
                Thread.sleep(1000);
            } catch (InterruptedException e) { Thread.currentThread().interrupt(); break; }
        }
    }

    private void updateConnectionStatus(String status) {
        SwingUtilities.invokeLater(() -> {
            connectionLabel.setText(status);
            switch (status) {
                case "CONNECTED":
                    connectionLabel.setForeground(ACCENT_GREEN);
                    connectionLed.setBackground(ACCENT_GREEN);
                    break;
                case "DISCONNECTED":
                    connectionLabel.setForeground(ACCENT_RED);
                    connectionLed.setBackground(ACCENT_RED);
                    break;
                case "RECONNECTING":
                    connectionLabel.setForeground(ACCENT_YELLOW);
                    connectionLed.setBackground(ACCENT_YELLOW);
                    break;
            }
            connectionLed.repaint();
        });
    }

    private void addEventToLog(String event) {
        String timestamp = new SimpleDateFormat("HH:mm:ss.SSS").format(new Date());
        SwingUtilities.invokeLater(() -> {
            eventLog.append("[" + timestamp + "] " + event + "\n");
            eventLog.setCaretPosition(eventLog.getDocument().getLength());
        });
    }

    public static void main(String[] args) {
        // Setare Look and Feel dark pe toate sistemele
        try {
            UIManager.setLookAndFeel(UIManager.getCrossPlatformLookAndFeelClassName());
        } catch (Exception ignored) {}

        SwingUtilities.invokeLater(Post1::new);
    }
}