package de.tommypiv.funsmp.funshop;

public final class ShopMath {
    private ShopMath() {}
    public static boolean validPrice(double value) { return Double.isFinite(value) && value >= 0.0; }
    public static int clampAmount(int amount, int maxStack) {
        if (amount < 1 || maxStack < 1) throw new IllegalArgumentException("Amount and maxStack must be positive");
        return Math.min(amount, maxStack);
    }
    public static double total(double unitPrice, int amount) {
        if (!validPrice(unitPrice) || amount < 1) throw new IllegalArgumentException("Invalid price or amount");
        double result = unitPrice * amount;
        if (!Double.isFinite(result)) throw new IllegalArgumentException("Price overflow");
        return result;
    }
}
