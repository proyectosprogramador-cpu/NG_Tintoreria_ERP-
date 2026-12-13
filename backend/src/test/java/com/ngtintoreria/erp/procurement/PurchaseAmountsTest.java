package com.ngtintoreria.erp.procurement;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

class PurchaseAmountsTest {
    private static BigDecimal n(String value) { return new BigDecimal(value); }

    @Test void twentyFiveKilogramsAtTenSolesWithEighteenPercentTax() {
        var subtotal=PurchaseAmounts.lineTotal(n("25"),n("10"),n("0"));
        var totals=PurchaseAmounts.totals(subtotal,n("0"),n("18"));
        assertThat(totals.subtotal()).isEqualByComparingTo("250");
        assertThat(totals.igv()).isEqualByComparingTo("45");
        assertThat(totals.total()).isEqualByComparingTo("295");
    }

    @Test void zeroTaxRemainsZeroInsteadOfFallingBackToEighteen() {
        var totals=PurchaseAmounts.totals(n("250"),n("0"),n("0"));
        assertThat(totals.igv()).isZero();
        assertThat(totals.total()).isEqualByComparingTo("250");
    }

    @Test void lineAndGlobalDiscountsAreAppliedBeforeTax() {
        var line=PurchaseAmounts.lineTotal(n("25"),n("10"),n("20"));
        var totals=PurchaseAmounts.totals(line,n("30"),n("18"));
        assertThat(totals.subtotal()).isEqualByComparingTo("230");
        assertThat(totals.discount()).isEqualByComparingTo("30");
        assertThat(totals.igv()).isEqualByComparingTo("36");
        assertThat(totals.total()).isEqualByComparingTo("236");
    }

    @Test void invalidDiscountsAreRejectedInsteadOfSilentlyRewritten() {
        assertThatThrownBy(()->PurchaseAmounts.lineTotal(n("1"),n("10"),n("11")))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("descuento de línea");
        assertThatThrownBy(()->PurchaseAmounts.totals(n("10"),n("11"),n("18")))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("descuento de la orden");
    }

    @Test void invalidPercentagesAndNegativeValuesAreRejected() {
        for(String rate:new String[]{"-1","100.0001"})
            assertThatThrownBy(()->PurchaseAmounts.rate(n(rate))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->PurchaseAmounts.rate(null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->PurchaseAmounts.lineTotal(n("0"),n("10"),n("0"))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->PurchaseAmounts.totals(n("10"),n("-1"),n("18"))).isInstanceOf(IllegalArgumentException.class);
    }

    @Test void decimalQuantitiesKeepTheExistingFourDecimalMoneyPrecision() {
        var subtotal=PurchaseAmounts.lineTotal(n("0.333333"),n("10"),n("0"));
        assertThat(subtotal).isEqualByComparingTo("3.3333");
        assertThat(PurchaseAmounts.totals(subtotal,n("0"),n("18")).total()).isEqualByComparingTo("3.9333");
    }
}
