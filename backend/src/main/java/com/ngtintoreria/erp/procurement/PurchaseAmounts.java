package com.ngtintoreria.erp.procurement;

import java.math.BigDecimal;
import java.math.RoundingMode;

/** Cálculos de la OC; mantiene la precisión histórica de cuatro decimales. */
final class PurchaseAmounts {
    private PurchaseAmounts() {}

    static BigDecimal rate(BigDecimal value) {
        if (value == null || value.signum() < 0 || value.compareTo(new BigDecimal("100")) > 0)
            throw new IllegalArgumentException("El IGV debe estar entre 0 y 100 por ciento");
        return value.setScale(4, RoundingMode.HALF_UP);
    }

    static BigDecimal lineTotal(BigDecimal quantity, BigDecimal price, BigDecimal discount) {
        if (quantity == null || quantity.signum() <= 0 || price == null || price.signum() < 0)
            throw new IllegalArgumentException("Revise la cantidad y el precio de la línea");
        BigDecimal gross = quantity.multiply(price).setScale(4, RoundingMode.HALF_UP);
        if (discount == null || discount.signum() < 0 || discount.compareTo(gross) > 0)
            throw new IllegalArgumentException("El descuento de línea no puede superar su importe");
        return gross.subtract(discount).setScale(4, RoundingMode.HALF_UP);
    }

    static Totals totals(BigDecimal subtotal, BigDecimal discount, BigDecimal igvRate) {
        if (discount == null || discount.signum() < 0 || discount.compareTo(subtotal) > 0)
            throw new IllegalArgumentException("El descuento de la orden no puede superar el subtotal");
        BigDecimal taxable = subtotal.subtract(discount);
        BigDecimal igv = taxable.multiply(rate(igvRate)).divide(new BigDecimal("100"), 4, RoundingMode.HALF_UP);
        return new Totals(subtotal.setScale(4, RoundingMode.HALF_UP),
                discount.setScale(4, RoundingMode.HALF_UP), igv,
                taxable.add(igv).setScale(4, RoundingMode.HALF_UP));
    }

    record Totals(BigDecimal subtotal, BigDecimal discount, BigDecimal igv, BigDecimal total) {}
}
