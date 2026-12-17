import java.awt.AlphaComposite;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.GradientPaint;
import java.awt.Graphics2D;
import java.awt.RadialGradientPaint;
import java.awt.RenderingHints;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Point2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.io.File;
import javax.imageio.ImageIO;

/**
 * Play 스토어 폰 스크린샷. Easy Edit store-listing/StoreShots.java 와 같은 카드다.
 * 밝은 바탕, 카드마다 다른 강조색, 굵은 제목, 배지, 화면 전체가 보이는 작은 폰, 옆에 붙는 메모.
 *
 * 원본 화면은 screenshots/ko 의 예전 카드에서 폰 안쪽만 잘라 raw/ko 에 둔다.
 *   java StoreShots.java
 * 를 play-store 폴더에서 실행하면 screenshots/ko/01~06 을 다시 쓴다.
 */
public final class StoreShots {

    private static final int W = 1080;
    private static final int H = 1920;

    private static final Color INK = new Color(0x10, 0x18, 0x28);
    private static final Color SUB = new Color(0x47, 0x54, 0x67);
    private static final Color WHITE = new Color(0xFF, 0xFF, 0xFF);
    private static final Color BEZEL = new Color(0x12, 0x16, 0x1F);
    private static final String FONT = "Malgun Gothic";

    private static final Color TEAL = new Color(0x0F, 0x5F, 0x6E);
    private static final Color BLUE = new Color(0x2F, 0x6B, 0xFF);
    private static final Color ORANGE = new Color(0xF2, 0x6B, 0x1D);
    private static final Color VIOLET = new Color(0x7A, 0x4D, 0xFF);
    private static final Color ROSE = new Color(0xE0, 0x3E, 0x6B);
    private static final Color NAVY = new Color(0x1E, 0x4B, 0x8F);

    /** 예전 카드(1080x1920) 안에서 폰 화면만. 베젤 190,259 크기 700x1360, 안쪽 여백 14. */
    private static final int CROP_X = 204;
    private static final int CROP_Y = 273;
    private static final int CROP_W = 672;
    private static final int CROP_H = 1332;

    private record Shot(
        String out,
        String line1, String line2, String sub,
        String[] badges, String note1, String note2, Color accent) {}

    private static final Shot[] KO = {
        new Shot("01-home",
            "이달 실적을", "한눈에", "투입비율, 판매금액, 재고경보",
            new String[] {"투입비율", "판매금액", "완성품", "단품생산", "재고경보"},
            "부족한 자재", "홈에서 바로", TEAL),
        new Shot("02-materials",
            "자재 입고와", "현재고", "번호, 품명, 안전재고를 바로 확인",
            new String[] {"검색", "바코드", "안전재고", "부족", "정상"},
            "부족한 것만", "빨갛게 표시", BLUE),
        new Shot("03-production",
            "날짜만 눌러", "생산실적", "넣으면 자재 투입이 자동으로 계산됩니다",
            new String[] {"달력", "생산계획", "바코드", "자동 투입"},
            "그날 수량만", "자재는 알아서", ORANGE),
        new Shot("04-barcode",
            "자동과 수동으로", "바코드", "코드집은 십자에 맞춰 터치해서 읽기",
            new String[] {"자동", "수동", "십자 조준", "터치해서 읽기"},
            "십자에 맞추고", "터치해서 읽기", VIOLET),
        new Shot("05-daily",
            "그날 만든", "단품과 완성품", "날짜를 고르면 그 실적만 나옵니다",
            new String[] {"일자별", "단품", "완성품", "판매금액"},
            "고른 날짜만", "실적이 나옵니다", ROSE),
        new Shot("06-more",
            "공장 암호로", "같이 씁니다", "기초정보 수정은 관리자 암호",
            new String[] {"완제품", "입출고", "재고조사", "월 마감", "권한"},
            "검색은 모두", "저장은 권한대로", NAVY),
    };

    public static void main(String[] args) throws Exception {
        File rawDir = new File("raw/ko");
        rawDir.mkdirs();
        File outDir = new File("screenshots/ko");
        BufferedImage[] screens = new BufferedImage[KO.length];
        for (int i = 0; i < KO.length; i++) {
            File rawFile = new File(rawDir, KO[i].out() + ".png");
            if (!rawFile.isFile()) {
                BufferedImage card = ImageIO.read(new File(outDir, KO[i].out() + ".png"));
                BufferedImage screen = new BufferedImage(CROP_W, CROP_H, BufferedImage.TYPE_INT_RGB);
                Graphics2D g = screen.createGraphics();
                g.drawImage(card, 0, 0, CROP_W, CROP_H, CROP_X, CROP_Y, CROP_X + CROP_W, CROP_Y + CROP_H, null);
                g.dispose();
                ImageIO.write(screen, "png", rawFile);
                System.out.println("cropped " + rawFile.getPath());
            }
            screens[i] = cleanStatusBar(ImageIO.read(rawFile));
        }
        for (int i = 0; i < KO.length; i++) {
            BufferedImage out = composePhone(screens[i], KO[i]);
            File file = new File(outDir, KO[i].out() + ".png");
            ImageIO.write(out, "png", file);
            System.out.println("wrote " + file.getPath() + " " + out.getWidth() + "x" + out.getHeight());
        }
    }

    private static BufferedImage composePhone(BufferedImage raw, Shot shot) {
        BufferedImage image = new BufferedImage(W, H, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = canvas(image);
        background(g, W, H, shot.accent(), W * 0.5f, H * 0.68f, 620f);

        int x0 = 76;
        Font head = fit(g, Font.BOLD, 88, W - 2 * x0, shot.line1(), shot.line2());
        FontMetrics hm = g.getFontMetrics(head);
        int y = 104 + hm.getAscent();
        g.setFont(head);
        g.setColor(INK);
        g.drawString(shot.line1(), x0, y);
        y += hm.getHeight() - 6;
        g.setColor(shot.accent());
        g.drawString(shot.line2(), x0, y);
        Font sub = fit(g, Font.PLAIN, 38, W - 2 * x0, shot.sub());
        g.setFont(sub);
        g.setColor(SUB);
        y += g.getFontMetrics(sub).getHeight() + 14;
        g.drawString(shot.sub(), x0, y);

        y = badges(g, shot.badges(), shot.accent(), x0, y + 40, W - 2 * x0, 34, 62);

        int top = y + 56;
        int height = H - top - 64;
        int width = Math.round(height * raw.getWidth() / (float) raw.getHeight());
        int px = (W - width) / 2;
        phone(g, raw, px, top, width, 1f);
        note(g, shot.note1(), shot.note2(), shot.accent(), px + width - 150, top + Math.round(height * 0.62f), 36, W);
        g.dispose();
        return image;
    }

    private static void background(Graphics2D g, int w, int h, Color accent, float cx, float cy, float r) {
        g.setPaint(new GradientPaint(0, 0, mix(WHITE, accent, 0.05f), 0, h, mix(WHITE, accent, 0.16f)));
        g.fillRect(0, 0, w, h);
        g.setPaint(new RadialGradientPaint(
            new Point2D.Float(cx, cy), r,
            new float[] {0f, 0.75f, 1f},
            new Color[] {alpha(accent, 70), alpha(accent, 36), alpha(accent, 0)}));
        g.fill(new Ellipse2D.Float(cx - r, cy - r, 2 * r, 2 * r));
    }

    private static int badges(Graphics2D g, String[] labels, Color accent, int x0, int y0, int maxWidth,
            int size, int height) {
        Font font = new Font(FONT, Font.BOLD, size);
        FontMetrics fm = g.getFontMetrics(font);
        int gap = 14;
        int x = x0;
        int y = y0;
        for (String label : labels) {
            int w = fm.stringWidth(label) + Math.round(height * 0.9f);
            if (x + w > x0 + maxWidth) {
                x = x0;
                y += height + gap;
            }
            RoundRectangle2D.Float box = new RoundRectangle2D.Float(x, y, w, height, height, height);
            g.setColor(alpha(accent, 26));
            g.fill(new RoundRectangle2D.Float(x, y + 4, w, height, height, height));
            g.setColor(WHITE);
            g.fill(box);
            g.setColor(alpha(accent, 90));
            g.setStroke(new BasicStroke(2f));
            g.draw(box);
            g.setFont(font);
            g.setColor(accent);
            g.drawString(label, x + (w - fm.stringWidth(label)) / 2f, y + (height - fm.getHeight()) / 2f + fm.getAscent());
            x += w + gap;
        }
        return y + height;
    }

    private static void note(Graphics2D g, String line1, String line2, Color accent, int x, int y, int size,
            int cardWidth) {
        Font bold = new Font(FONT, Font.BOLD, size);
        Font plain = new Font(FONT, Font.PLAIN, Math.round(size * 0.8f));
        FontMetrics bm = g.getFontMetrics(bold);
        FontMetrics pm = g.getFontMetrics(plain);
        int pad = Math.round(size * 0.8f);
        int w = Math.max(bm.stringWidth(line1), pm.stringWidth(line2)) + 2 * pad;
        int h = bm.getHeight() + pm.getHeight() + Math.round(pad * 1.4f);
        int limit = cardWidth - 40;
        if (x + w > limit) x = limit - w;
        if (x < 40) x = 40;
        for (int i = 14; i > 0; i--) {
            g.setColor(new Color(0, 0, 0, 5));
            g.fill(new RoundRectangle2D.Float(x - i, y - i + 14, w + 2 * i, h + 2 * i, 36 + i, 36 + i));
        }
        g.setColor(accent);
        g.fill(new RoundRectangle2D.Float(x, y, w, h, 36, 36));
        g.setFont(bold);
        g.setColor(WHITE);
        int ty = y + Math.round(pad * 0.7f) + bm.getAscent();
        g.drawString(line1, x + pad, ty);
        g.setFont(plain);
        g.setColor(new Color(255, 255, 255, 225));
        g.drawString(line2, x + pad, ty + bm.getDescent() + pm.getAscent() + 4);
    }

    private static void phone(Graphics2D g, BufferedImage raw, int x, int y, int width, float alpha) {
        int height = Math.round(raw.getHeight() * (width / (float) raw.getWidth()));
        int bezel = 12;
        float radius = 44f;
        g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, alpha));
        for (int i = 22; i > 0; i--) {
            g.setColor(new Color(16, 24, 40, 6));
            g.fill(new RoundRectangle2D.Float(
                x - bezel - i * 1.4f, y - bezel - i * 0.4f + 26,
                width + 2 * bezel + i * 2.8f, height + 2 * bezel + i * 2.2f,
                radius + i * 2, radius + i * 2));
        }
        g.setColor(BEZEL);
        g.fill(new RoundRectangle2D.Float(
            x - bezel, y - bezel, width + 2 * bezel, height + 2 * bezel, radius + bezel, radius + bezel));
        BufferedImage screen = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        Graphics2D s = canvas(screen);
        s.setColor(Color.WHITE);
        s.fill(new RoundRectangle2D.Float(0, 0, width, height, radius, radius));
        s.setComposite(AlphaComposite.SrcIn);
        s.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        s.drawImage(raw, 0, 0, width, height, null);
        s.dispose();
        g.drawImage(screen, x, y, null);
        g.setComposite(AlphaComposite.SrcOver);
    }

    private static Font fit(Graphics2D g, int style, int size, int maxWidth, String... lines) {
        Font font = new Font(FONT, style, size);
        while (size > 24) {
            FontMetrics fm = g.getFontMetrics(font);
            int widest = 0;
            for (String line : lines) widest = Math.max(widest, fm.stringWidth(line));
            if (widest <= maxWidth) break;
            size -= 2;
            font = new Font(FONT, style, size);
        }
        return font;
    }

    private static Color mix(Color a, Color b, float t) {
        return new Color(
            Math.round(a.getRed() + (b.getRed() - a.getRed()) * t),
            Math.round(a.getGreen() + (b.getGreen() - a.getGreen()) * t),
            Math.round(a.getBlue() + (b.getBlue() - a.getBlue()) * t));
    }

    private static Color alpha(Color c, int a) {
        return new Color(c.getRed(), c.getGreen(), c.getBlue(), a);
    }

    /** 가짜 상태막대(9:41)를 화면 배경색으로 지운다. */
    private static BufferedImage cleanStatusBar(BufferedImage raw) {
        BufferedImage copy = new BufferedImage(raw.getWidth(), raw.getHeight(), BufferedImage.TYPE_INT_RGB);
        Graphics2D g = copy.createGraphics();
        g.drawImage(raw, 0, 0, null);
        g.setColor(new Color(raw.getRGB(raw.getWidth() / 2, 8)));
        g.fillRect(0, 0, raw.getWidth(), 36);
        g.dispose();
        return copy;
    }

    private static Graphics2D canvas(BufferedImage image) {
        Graphics2D g = image.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
        return g;
    }
}
