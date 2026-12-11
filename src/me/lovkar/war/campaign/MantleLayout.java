package me.lovkar.war.campaign;

/**
 * Where the pieces of the Mantle wagon (style 3) are: written by tools/make_wagons.py from the drawing (tools/wagon_mantle.py),
 * so do not edit it by hand - change the drawing and run the script, whose --check compares this file.
 *
 * <p>Drawing units: 16 to the block, x across (centre 8), y up (ground 0), z along the wagon with its front at +z; the wagon
 * display stands at (8, 8, 8) of the drawing, so a point p of it is (p - 8) / 16 blocks from the display, before the
 * display's yaw. Every moving part's model is drawn round its pivot (see the script), so a part's display only needs the
 * pivot and the turn or scale about it.</p>
 */
final class MantleLayout {
    private MantleLayout() {
    }

    /** The parts' numbers: the custom model data of a part is style * 1000 + level * 100 + part. */
    static final int GLOW = 1;
    static final int EYE_L = 2;
    static final int EYE_R = 3;
    static final int TENT_A = 4;
    static final int TENT_A_TIP = 5;
    static final int TENT_B = 6;
    static final int TENT_C = 7;
    static final int TENT_D = 8;
    static final int WHEEL_BIG = 9;
    static final int WHEEL_SMALL = 10;
    static final int EYES_SCREEN_L = 11;
    static final int EYES_SCREEN_R = 12;

    /** By post level (0 and 1 have no wagon): every part as it is placed, {part, pivot x, y, z, the part it rides on or 0}. */
    static final double[][][] PARTS = {
            {},
            {},
            {{2, 6.1, 20.4, 15.2, 0}, {3, 9.9, 20.4, 15.2, 0}, {4, 12.2, 16.2, 16.3, 0}, {7, 3.8, 16.2, 16.3, 0}, {9, 0.7, 8.0, 4.0, 0}, {9, 15.3, 8.0, 4.0, 0}},
            {{1, 8.0, 8.0, 8.0, 0}, {2, 5.7, 20.6, 15.2, 0}, {3, 10.3, 20.6, 15.2, 0}, {4, 13.0, 16.2, 16.5, 0}, {7, 3.0, 16.2, 16.5, 0}, {9, -0.3, 8.0, -7.0, 0}, {9, 16.3, 8.0, -7.0, 0}, {10, -0.3, 6.0, 8.0, 0}, {10, 16.3, 6.0, 8.0, 0}},
            {{1, 8.0, 8.0, 8.0, 0}, {2, 5.4, 20.0, 15.5, 0}, {3, 10.6, 20.0, 15.5, 0}, {4, 13.6, 16.2, 16.6, 0}, {5, 12.299, 7.959, 16.6, 4}, {7, 2.4, 16.2, 16.6, 0}, {9, -1.5, 8.0, -7.0, 0}, {9, 17.5, 8.0, -7.0, 0}, {10, -1.5, 6.0, 9.0, 0}, {10, 17.5, 6.0, 9.0, 0}},
            {{1, 8.0, 8.0, 8.0, 0}, {2, 5.1, 21.6, 15.3, 0}, {3, 10.9, 21.6, 15.3, 0}, {11, 0.15, 21.95, 4.0, 0}, {12, 15.85, 21.95, 4.0, 0}, {4, 13.6, 16.2, 16.6, 0}, {5, 12.299, 7.959, 16.6, 4}, {7, 2.4, 16.2, 16.6, 0}, {6, 11.2, 16.2, 16.6, 0}, {8, 4.8, 16.2, 16.6, 0}, {9, -1.5, 8.0, -7.0, 0}, {9, 17.5, 8.0, -7.0, 0}, {10, -1.5, 6.0, 9.0, 0}, {10, 17.5, 6.0, 9.0, 0}}
    };

    /** By post level: the cloak, {z from, z to, the centre height and radius of its widest arch, its top}. */
    static final double[][] HOOD = {
            {},
            {},
            {-8.0, 16.2, 21.2, 5.5, 26.7},
            {-15.0, 16.3, 22.4, 6.3, 28.7},
            {-15.0, 16.6, 22.2, 7.2, 29.4},
            {-15.0, 16.4, 23.9, 7.4, 31.3}
    };

    /** By post level: the lit screens, {centre x, y, z, half size x, y, z, outward normal x, z}. */
    static final double[][][] SCREENS = {
            {},
            {},
            {},
            {{16.7, 19.5, 14.22, 1.75, 1.55, 0.0, 0.0, 1.0}},
            {{0.45, 19.2, 5.5, 0.0, 1.0, 6.1, -1.0, 0.0}, {15.55, 19.2, 5.5, 0.0, 1.0, 6.1, 1.0, 0.0}},
            {{0.15, 20.5, 4.0, 0.0, 2.5, 10.1, -1.0, 0.0}, {15.85, 20.5, 4.0, 0.0, 2.5, 10.1, 1.0, 0.0}, {8.0, 16.38, 19.4, 1.29, 1.13, 0.0, 0.0, 1.0}}
    };

    /** The wheels' radius, by part. */
    static final double WHEEL_BIG_R = 8.0;
    static final double WHEEL_SMALL_R = 6.0;
}
