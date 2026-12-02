package emu.grasscutter.game.city;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Guards the constructor Morphia needs.
 *
 * <p>Stored player documents are decoded by calling a no-argument constructor and then setting the
 * fields. When this class only had {@code CityInfoData(int)}, every login whose player had saved
 * city progress failed with "No suitable constructor found for type CityInfoData".
 */
public final class CityInfoDataTest {
    @Test
    @DisplayName("Morphia can instantiate stored city info")
    public void hasNoArgumentConstructor() {
        var city =
                assertDoesNotThrow(
                        () -> CityInfoData.class.getDeclaredConstructor().newInstance(),
                        "Morphia needs a no-argument constructor");

        assertEquals(1, city.getLevel(), "the field initializers must survive decoding");
        assertEquals(0, city.getNumCrystal(), "the field initializers must survive decoding");
    }
}
