import javax.swing.*;
import java.awt.*;
import java.awt.geom.*;
import java.awt.image.BufferedImage;

/**
 * GaugePanel - Componentă Swing personalizată care desenează un ceas analogic
 * profesional de tip instrument de bord (speedometer / forță frânare).
 *
 * Caracteristici:
 *   - Arc de 270° cu zone colorate (verde → galben → roșu)
 *   - Gradații majore și minore cu etichete numerice
 *   - Ac indicator cu efect de umbră și glow
 *   - Afișaj digital LCD în centru
 *   - Efect de bezel metalic
 *   - Titlu și unitate de măsură
 *   - Animație fluidă a acului (interpolare liniară)
 */
public class GaugePanel extends JPanel {

    private double value = 0;
    private double targetValue = 0;
    private double minValue = 0;
    private double maxValue = 200;
    private String title = "SPEED";
    private String unit = "km/h";

    // Zone colorate: [start%, end%, Color]
    private double greenZoneEnd = 0.6;   // 0-60% verde
    private double yellowZoneEnd = 0.8;  // 60-80% galben
    // 80-100% roșu

    // Culori temă dark
    private static final Color BG_DARK = new Color(25, 25, 30);
    private static final Color BEZEL_OUTER = new Color(60, 62, 68);
    private static final Color BEZEL_INNER = new Color(35, 36, 40);
    private static final Color FACE_COLOR = new Color(18, 18, 22);
    private static final Color TICK_COLOR = new Color(200, 200, 210);
    private static final Color TICK_MINOR_COLOR = new Color(100, 100, 110);
    private static final Color LABEL_COLOR = new Color(220, 220, 230);
    private static final Color NEEDLE_COLOR = new Color(255, 50, 50);
    private static final Color NEEDLE_GLOW = new Color(255, 50, 50, 80);
    private static final Color LCD_BG = new Color(10, 10, 12);
    private static final Color LCD_BORDER = new Color(60, 60, 70);
    private static final Color LCD_TEXT = new Color(0, 255, 140);
    private static final Color TITLE_COLOR = new Color(180, 180, 195);

    private static final Color ARC_GREEN = new Color(0, 200, 80);
    private static final Color ARC_YELLOW = new Color(255, 200, 0);
    private static final Color ARC_RED = new Color(255, 40, 40);

    // Arc range: 270 degrees, starting from 225° (bottom-left) going clockwise
    private static final double ARC_START_ANGLE = 225.0; // degrees from 3 o'clock, CCW
    private static final double ARC_SWEEP = 270.0;

    // Animație
    private Timer animTimer;
    private static final double ANIM_SPEED = 0.12;

    // Cache imagine background
    private BufferedImage bgCache;
    private int cachedWidth = -1, cachedHeight = -1;

    public GaugePanel(String title, String unit, double minValue, double maxValue) {
        this.title = title;
        this.unit = unit;
        this.minValue = minValue;
        this.maxValue = maxValue;
        this.value = minValue;
        this.targetValue = minValue;

        setOpaque(true);
        setBackground(BG_DARK);
        setPreferredSize(new Dimension(300, 300));

        // Timer pentru animație fluidă a acului
        animTimer = new Timer(16, e -> {
            if (Math.abs(value - targetValue) > 0.5) {
                value += (targetValue - value) * ANIM_SPEED;
                bgCache = null; // invalidează cache-ul - redesenează tot
                repaint();
            } else if (value != targetValue) {
                value = targetValue;
                bgCache = null;
                repaint();
            }
        });
        animTimer.start();
    }

    /** Setează valoarea țintă - acul se va deplasa animat. */
    public void setValue(double val) {
        this.targetValue = Math.max(minValue, Math.min(maxValue, val));
        repaint();
    }

    public double getValue() {
        return targetValue;
    }

    /** Setează zonele colorate (procente din scală). */
    public void setZones(double greenEnd, double yellowEnd) {
        this.greenZoneEnd = greenEnd;
        this.yellowZoneEnd = yellowEnd;
        bgCache = null;
        repaint();
    }

    @Override
    protected void paintComponent(Graphics g) {
        super.paintComponent(g);
        Graphics2D g2 = (Graphics2D) g.create();
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_LCD_HRGB);
        g2.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);

        int w = getWidth();
        int h = getHeight();
        int size = Math.min(w, h);
        int cx = w / 2;
        int cy = h / 2;

        // Background
        g2.setColor(BG_DARK);
        g2.fillRect(0, 0, w, h);

        // Desenează gauge-ul
        drawBezel(g2, cx, cy, size);
        drawFace(g2, cx, cy, size);
        drawColoredArc(g2, cx, cy, size);
        drawTicks(g2, cx, cy, size);
        drawNeedle(g2, cx, cy, size);
        drawCenterCap(g2, cx, cy, size);
        drawLCD(g2, cx, cy, size);
        drawTitle(g2, cx, cy, size);

        g2.dispose();
    }

    /** Desenează bezel-ul metalic exterior. */
    private void drawBezel(Graphics2D g2, int cx, int cy, int size) {
        int outerR = (int)(size * 0.48);
        int innerR = (int)(size * 0.44);

        // Bezel exterior - gradient radial pentru efect metalic
        RadialGradientPaint bezelGrad = new RadialGradientPaint(
            new Point2D.Float(cx - outerR / 4f, cy - outerR / 4f),
            outerR * 1.2f,
            new float[]{0f, 0.5f, 1f},
            new Color[]{new Color(100, 102, 110), BEZEL_OUTER, new Color(40, 42, 48)}
        );
        g2.setPaint(bezelGrad);
        g2.fillOval(cx - outerR, cy - outerR, outerR * 2, outerR * 2);

        // Bezel interior
        g2.setColor(BEZEL_INNER);
        g2.fillOval(cx - innerR, cy - innerR, innerR * 2, innerR * 2);
    }

    /** Desenează fața cadranului (fundal negru). */
    private void drawFace(Graphics2D g2, int cx, int cy, int size) {
        int faceR = (int)(size * 0.42);

        // Gradient subtil pe fața cadranului
        RadialGradientPaint faceGrad = new RadialGradientPaint(
            new Point2D.Float(cx, cy - faceR / 3f),
            faceR * 1.1f,
            new float[]{0f, 0.7f, 1f},
            new Color[]{new Color(30, 30, 35), FACE_COLOR, new Color(10, 10, 14)}
        );
        g2.setPaint(faceGrad);
        g2.fillOval(cx - faceR, cy - faceR, faceR * 2, faceR * 2);
    }

    /** Desenează arcul colorat (zone verde/galben/roșu). */
    private void drawColoredArc(Graphics2D g2, int cx, int cy, int size) {
        int arcR = (int)(size * 0.38);
        int arcThickness = (int)(size * 0.025);
        Stroke oldStroke = g2.getStroke();
        g2.setStroke(new BasicStroke(arcThickness, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));

        int arcBounds = arcR;
        Rectangle2D arcRect = new Rectangle2D.Double(
            cx - arcBounds, cy - arcBounds, arcBounds * 2, arcBounds * 2
        );

        // Zona verde: de la start până la greenZoneEnd
        drawArcSegment(g2, arcRect, 0, greenZoneEnd, ARC_GREEN);
        // Zona galbenă: de la greenZoneEnd la yellowZoneEnd
        drawArcSegment(g2, arcRect, greenZoneEnd, yellowZoneEnd, ARC_YELLOW);
        // Zona roșie: de la yellowZoneEnd la 1.0
        drawArcSegment(g2, arcRect, yellowZoneEnd, 1.0, ARC_RED);

        g2.setStroke(oldStroke);
    }

    private void drawArcSegment(Graphics2D g2, Rectangle2D rect, double startPct, double endPct, Color color) {
        double startAngle = ARC_START_ANGLE - startPct * ARC_SWEEP;
        double sweepAngle = -(endPct - startPct) * ARC_SWEEP;

        g2.setColor(new Color(color.getRed(), color.getGreen(), color.getBlue(), 60));
        g2.draw(new Arc2D.Double(rect, startAngle, sweepAngle, Arc2D.OPEN));
        g2.setColor(color);
        g2.draw(new Arc2D.Double(rect, startAngle, sweepAngle, Arc2D.OPEN));
    }

    /** Desenează gradațiile (majore și minore) și etichetele numerice. */
    private void drawTicks(Graphics2D g2, int cx, int cy, int size) {
        double range = maxValue - minValue;
        int majorInterval = getMajorTickInterval(range);
        int minorInterval = majorInterval / 2;

        double outerR = size * 0.36;
        double majorInnerR = size * 0.30;
        double minorInnerR = size * 0.33;
        double labelR = size * 0.24;

        Font majorFont = new Font("Consolas", Font.BOLD, Math.max(10, size / 22));
        g2.setFont(majorFont);

        for (double v = minValue; v <= maxValue; v += minorInterval) {
            double pct = (v - minValue) / range;
            double angle = Math.toRadians(ARC_START_ANGLE - pct * ARC_SWEEP);

            double cosA = Math.cos(angle);
            double sinA = -Math.sin(angle); // Y invertit în Swing

            double ox = cx + outerR * cosA;
            double oy = cy + outerR * sinA;

            boolean isMajor = Math.abs(v % majorInterval) < 0.001 || Math.abs(v % majorInterval - majorInterval) < 0.001;

            if (isMajor) {
                double ix = cx + majorInnerR * cosA;
                double iy = cy + majorInnerR * sinA;

                g2.setStroke(new BasicStroke(2.0f));
                g2.setColor(TICK_COLOR);
                g2.draw(new Line2D.Double(ox, oy, ix, iy));

                // Etichetă numerică
                String label = String.valueOf((int) v);
                FontMetrics fm = g2.getFontMetrics();
                int lw = fm.stringWidth(label);
                int lh = fm.getAscent();
                double lx = cx + labelR * cosA - lw / 2.0;
                double ly = cy + labelR * sinA + lh / 3.0;
                g2.setColor(LABEL_COLOR);
                g2.drawString(label, (float) lx, (float) ly);
            } else {
                double ix = cx + minorInnerR * cosA;
                double iy = cy + minorInnerR * sinA;

                g2.setStroke(new BasicStroke(1.0f));
                g2.setColor(TICK_MINOR_COLOR);
                g2.draw(new Line2D.Double(ox, oy, ix, iy));
            }
        }
    }

    private int getMajorTickInterval(double range) {
        if (range <= 10) return 2;
        if (range <= 50) return 10;
        if (range <= 100) return 20;
        if (range <= 200) return 20;
        return 50;
    }

    /** Desenează acul indicator cu efect de glow și umbră. */
    private void drawNeedle(Graphics2D g2, int cx, int cy, int size) {
        double pct = (value - minValue) / (maxValue - minValue);
        double angle = Math.toRadians(ARC_START_ANGLE - pct * ARC_SWEEP);

        double needleLen = size * 0.32;
        double tailLen = size * 0.08;
        double needleWidth = size * 0.015;

        double cosA = Math.cos(angle);
        double sinA = -Math.sin(angle);

        double tipX = cx + needleLen * cosA;
        double tipY = cy + needleLen * sinA;
        double tailX = cx - tailLen * cosA;
        double tailY = cy - tailLen * sinA;

        // Perpendiculare pentru lățimea acului
        double perpX = -sinA * needleWidth;
        double perpY = cosA * needleWidth;

        // Glow (umbre roșii în jurul acului)
        g2.setColor(NEEDLE_GLOW);
        g2.setStroke(new BasicStroke((float)(needleWidth * 4), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g2.draw(new Line2D.Double(cx, cy, tipX, tipY));

        // Ac principal - formă triunghiulară
        GeneralPath needle = new GeneralPath();
        needle.moveTo(tipX, tipY);
        needle.lineTo(cx + perpX, cy + perpY);
        needle.lineTo(tailX, tailY);
        needle.lineTo(cx - perpX, cy - perpY);
        needle.closePath();

        // Umbra acului
        AffineTransform shadow = AffineTransform.getTranslateInstance(2, 2);
        Shape shadowShape = shadow.createTransformedShape(needle);
        g2.setColor(new Color(0, 0, 0, 100));
        g2.fill(shadowShape);

        // Acul cu gradient
        GradientPaint needleGrad = new GradientPaint(
            (float)(cx - perpX * 2), (float)(cy - perpY * 2), new Color(220, 30, 30),
            (float)(cx + perpX * 2), (float)(cy + perpY * 2), new Color(180, 10, 10)
        );
        g2.setPaint(needleGrad);
        g2.fill(needle);

        // Contur ac
        g2.setColor(new Color(255, 80, 80));
        g2.setStroke(new BasicStroke(0.5f));
        g2.draw(needle);
    }

    /** Desenează capacul central al acului. */
    private void drawCenterCap(Graphics2D g2, int cx, int cy, int size) {
        int capR = (int)(size * 0.04);

        // Umbra capacului
        g2.setColor(new Color(0, 0, 0, 80));
        g2.fillOval(cx - capR + 1, cy - capR + 1, capR * 2, capR * 2);

        // Capac cu gradient metalic
        RadialGradientPaint capGrad = new RadialGradientPaint(
            new Point2D.Float(cx - capR / 3f, cy - capR / 3f),
            capR * 1.5f,
            new float[]{0f, 0.5f, 1f},
            new Color[]{new Color(180, 180, 190), new Color(100, 100, 110), new Color(50, 50, 55)}
        );
        g2.setPaint(capGrad);
        g2.fillOval(cx - capR, cy - capR, capR * 2, capR * 2);

        // Contur capac
        g2.setColor(new Color(70, 70, 80));
        g2.setStroke(new BasicStroke(1f));
        g2.drawOval(cx - capR, cy - capR, capR * 2, capR * 2);
    }

    /** Desenează afișajul LCD digital cu valoarea curentă. */
    private void drawLCD(Graphics2D g2, int cx, int cy, int size) {
        int lcdW = (int)(size * 0.30);
        int lcdH = (int)(size * 0.10);
        int lcdX = cx - lcdW / 2;
        int lcdY = cy + (int)(size * 0.12);

        // Fundal LCD
        g2.setColor(LCD_BG);
        g2.fillRoundRect(lcdX, lcdY, lcdW, lcdH, 6, 6);

        // Bordură LCD
        g2.setColor(LCD_BORDER);
        g2.setStroke(new BasicStroke(1.5f));
        g2.drawRoundRect(lcdX, lcdY, lcdW, lcdH, 6, 6);

        // Valoare digitală
        String digitalVal = String.format("%.1f", value);
        Font lcdFont = new Font("Consolas", Font.BOLD, Math.max(12, size / 16));
        g2.setFont(lcdFont);
        FontMetrics fm = g2.getFontMetrics();

        // Efect glow pe text LCD
        g2.setColor(new Color(0, 255, 140, 40));
        g2.drawString(digitalVal, lcdX + (lcdW - fm.stringWidth(digitalVal)) / 2 + 1,
            lcdY + lcdH / 2 + fm.getAscent() / 3 + 1);

        g2.setColor(LCD_TEXT);
        g2.drawString(digitalVal, lcdX + (lcdW - fm.stringWidth(digitalVal)) / 2,
            lcdY + lcdH / 2 + fm.getAscent() / 3);

        // Unitate de măsură sub LCD
        Font unitFont = new Font("Arial", Font.BOLD, Math.max(9, size / 28));
        g2.setFont(unitFont);
        fm = g2.getFontMetrics();
        g2.setColor(TITLE_COLOR);
        g2.drawString(unit, cx - fm.stringWidth(unit) / 2, lcdY + lcdH + fm.getAscent() + 4);
    }

    /** Desenează titlul gauge-ului. */
    private void drawTitle(Graphics2D g2, int cx, int cy, int size) {
        Font titleFont = new Font("Arial", Font.BOLD, Math.max(11, size / 20));
        g2.setFont(titleFont);
        FontMetrics fm = g2.getFontMetrics();

        // Titlu deasupra LCD
        int titleY = cy - (int)(size * 0.06);
        g2.setColor(TITLE_COLOR);
        g2.drawString(title, cx - fm.stringWidth(title) / 2, titleY);
    }
}
