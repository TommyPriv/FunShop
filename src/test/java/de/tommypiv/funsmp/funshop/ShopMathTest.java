package de.tommypiv.funsmp.funshop;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ShopMathTest {
    @Test void computesTotals() { assertEquals(240.0, ShopMath.total(15.0, 16)); }
    @Test void clampsStackAmounts() { assertEquals(64, ShopMath.clampAmount(100, 64)); }
    @Test void rejectsInvalidPrices() { assertThrows(IllegalArgumentException.class, () -> ShopMath.total(-1, 2)); }
    @Test void rejectsNonFinitePrices() { assertFalse(ShopMath.validPrice(Double.NaN)); }
}
