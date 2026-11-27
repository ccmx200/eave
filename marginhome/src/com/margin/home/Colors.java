package com.margin.home;

/**
 * 全局语义色（文字 + 表面 + 图标）。
 *
 * <p>夜航模式由主页背景（stars / redflow）驱动，不是系统的 uiMode night，
 * 所以不能用 values-night 资源限定符；这里用一个进程内的状态位统一供给色值。
 * 所有动态创建的视图都应调用 primary()/surface()/icon() 等方法取色，
 * 而不是写死 0xFF17181A / 0xFFFFFFFF 这类常量——这样切模式时新建的面板也天然正确。</p>
 */
public final class Colors {

    private static volatile boolean night;

    // 日间（与 res/values/colors.xml 保持一致）
    private static final int DAY_PRIMARY = 0xFF17181A;
    private static final int DAY_BODY = 0xFF3A3C42;
    private static final int DAY_SECONDARY = 0xFF5F6167;
    private static final int DAY_MUTED = 0xFF767880;
    private static final int DAY_FAINT = 0xFF8E9096;

    // 夜间（暖米色系，深底上保证对比度）
    // 五级必须互不相同，否则 map() 反向映射无法区分来源、切回白天会串色。
    private static final int NIGHT_PRIMARY = 0xFFF4EBDD;
    private static final int NIGHT_BODY = 0xFFE0D2BC;
    private static final int NIGHT_SECONDARY = 0xFFC9BBA8;
    private static final int NIGHT_MUTED = 0xFFB5A793;
    private static final int NIGHT_FAINT = 0xFFA69782;

    // 日间表面色（与原有 drawable / 面板硬编码一致）
    private static final int DAY_SURFACE = 0xE6F7F6F2;      // 面板遮罩
    private static final int DAY_CARD = 0xFAFFFFFF;         // 卡片主体
    private static final int DAY_CHIP = 0xFFF6F5F2;         // 胶囊 / 小按钮
    private static final int DAY_CHIP_PRESSED = 0xFFE4F6FD;
    private static final int DAY_DIVIDER = 0x14000000;
    private static final int DAY_ICON = 0xFF17181A;

    // 夜间表面色（深炭灰 + 轻暖边，不用纯黑以免和背景糊在一起）
    private static final int NIGHT_SURFACE = 0xE21B1D21;
    private static final int NIGHT_CARD = 0xF2262A30;
    private static final int NIGHT_CHIP = 0xFF343940;
    private static final int NIGHT_CHIP_PRESSED = 0xFF414852;
    private static final int NIGHT_DIVIDER = 0x24FFFFFF;
    private static final int NIGHT_ICON = 0xFFE0D2BC;

    private Colors() { }

    /** 由 MainActivity.applyBackgroundSettings 在每次背景模式变化时同步。 */
    public static void setNight(boolean value) { night = value; }

    public static boolean isNight() { return night; }

    /** 主标题、钟面。 */
    public static int primary() { return night ? NIGHT_PRIMARY : DAY_PRIMARY; }

    /** 次级正文（原 0xFF3A3C42）。 */
    public static int body() { return night ? NIGHT_BODY : DAY_BODY; }

    /** 次要信息（原 0xFF5F6167 / colors.xml text_secondary）。 */
    public static int secondary() { return night ? NIGHT_SECONDARY : DAY_SECONDARY; }

    /** 弱化文字（原 0xFF767880 / colors.xml text_muted）。 */
    public static int muted() { return night ? NIGHT_MUTED : DAY_MUTED; }

    /** 最弱文字（原 0xFF8E9096 / colors.xml text_faint）。 */
    public static int faint() { return night ? NIGHT_FAINT : DAY_FAINT; }

    /** 面板遮罩背景。 */
    public static int surface() { return night ? NIGHT_SURFACE : DAY_SURFACE; }

    /** 卡片主体背景。 */
    public static int card() { return night ? NIGHT_CARD : DAY_CARD; }

    /** 胶囊 / 小按钮背景。 */
    public static int chip() { return night ? NIGHT_CHIP : DAY_CHIP; }

    /** 胶囊按下态。 */
    public static int chipPressed() { return night ? NIGHT_CHIP_PRESSED : DAY_CHIP_PRESSED; }

    /** 分隔线。 */
    public static int divider() { return night ? NIGHT_DIVIDER : DAY_DIVIDER; }

    /** 单色图标（vector stroke / compound drawable）。彩色图像不要用它。 */
    public static int icon() { return night ? NIGHT_ICON : DAY_ICON; }

    /**
     * 把一个在当前模式下取到的语义色映射到另一种模式。
     * 已是目标模式的色值会原样返回，因此可安全重复调用（幂等）。
     */
    public static int map(int color) {
        if (night) {
            if (color == DAY_PRIMARY) return NIGHT_PRIMARY;
            if (color == DAY_BODY) return NIGHT_BODY;
            if (color == DAY_SECONDARY) return NIGHT_SECONDARY;
            if (color == DAY_MUTED) return NIGHT_MUTED;
            if (color == DAY_FAINT) return NIGHT_FAINT;
        } else {
            if (color == NIGHT_PRIMARY) return DAY_PRIMARY;
            if (color == NIGHT_BODY) return DAY_BODY;
            if (color == NIGHT_SECONDARY) return DAY_SECONDARY;
            if (color == NIGHT_MUTED) return DAY_MUTED;
            if (color == NIGHT_FAINT) return DAY_FAINT;
        }
        return color;
    }
}
