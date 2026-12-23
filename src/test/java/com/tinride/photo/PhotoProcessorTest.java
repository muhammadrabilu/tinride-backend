package com.tinride.photo;

import static org.assertj.core.api.Assertions.assertThat;

import java.awt.image.BufferedImage;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** EXIF orientation: where the stored image's top-left (red) and top-right (blue) corners end up when shown upright. */
class PhotoProcessorTest {

    private static final int RED = 0xFFFF0000, BLUE = 0xFF0000FF;

    @ParameterizedTest(name = "orientation {0}")
    @CsvSource({
            // orientation, red at, blue at (TL, TR, BL, BR of the upright image)
            "1, TL, TR",
            "2, TR, TL",
            "3, BR, BL",
            "4, BL, BR",
            "5, TL, BL",
            "6, TR, BR",
            "7, BR, TR",
            "8, BL, TL",
    })
    void cornersLandWhereTheTagSays(int orientation, String red, String blue) {
        int w = 40, h = 20;
        BufferedImage stored = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        stored.setRGB(0, 0, RED);
        stored.setRGB(w - 1, 0, BLUE);

        BufferedImage upright = PhotoProcessor.upright(stored, orientation);
        boolean swapped = orientation >= 5;
        assertThat(upright.getWidth()).isEqualTo(swapped ? h : w);
        assertThat(upright.getHeight()).isEqualTo(swapped ? w : h);
        assertThat(corner(upright, red)).isEqualTo(RED);
        assertThat(corner(upright, blue)).isEqualTo(BLUE);
    }

    private static int corner(BufferedImage img, String which) {
        int x = which.endsWith("R") ? img.getWidth() - 1 : 0;
        int y = which.startsWith("B") ? img.getHeight() - 1 : 0;
        return img.getRGB(x, y);
    }
}
