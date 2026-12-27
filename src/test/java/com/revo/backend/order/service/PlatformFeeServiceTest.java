package com.revo.backend.order.service;

import com.revo.backend.order.config.PlatformFeeConfig;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class PlatformFeeServiceTest {

    private final PlatformFeeConfig defaultConfig = new PlatformFeeConfig(
            100_000L,
            1_000_000L,
            new BigDecimal("10.00"),
            new BigDecimal("5.00"),
            new BigDecimal("3.00"),
            150_000L
    );

    private final PlatformFeeService service = new PlatformFeeService(defaultConfig);

    @ParameterizedTest(name = "price={0} -> rate={1}%, fee={2}, payout={3}")
    @CsvSource({
            "99999,     10.00, 10000,   89999",
            "100000,    5.00,  5000,    95000",
            "500000,    5.00,  25000,   475000",
            "1000000,   5.00,  50000,   950000",
            "1000001,   3.00,  30000,   970001",
            "4999999,   3.00,  150000,  4849999",
            "5000000,   3.00,  150000,  4850000",
            "20000000,  3.00,  150000,  19850000"
    })
    void shouldCalculatePlatformFeeAcrossAllTiersAndCap(
            long transactionPrice,
            String expectedRate,
            long expectedFee,
            long expectedPayout
    ) {
        PlatformFeeService.PlatformFeeBreakdown breakdown = service.calculate(transactionPrice);

        assertEquals(new BigDecimal(expectedRate), breakdown.ratePercent());
        assertEquals(expectedFee, breakdown.feeAmount());
        assertEquals(expectedPayout, breakdown.sellerPayoutAmount());
        assertEquals(transactionPrice, breakdown.sellerPayoutAmount() + breakdown.feeAmount());
    }

    @Test
    void shouldRejectNonPositiveTransactionPrice() {
        assertThrows(IllegalArgumentException.class, () -> service.calculate(0L));
        assertThrows(IllegalArgumentException.class, () -> service.calculate(-1_000L));
    }

    @Test
    void shouldFailFastOnInvalidPlatformFeeConfig() {
        assertThrows(IllegalArgumentException.class, () -> new PlatformFeeConfig(
                0L, 1_000_000L, new BigDecimal("10.00"), new BigDecimal("5.00"), new BigDecimal("3.00"), 150_000L
        ));
        assertThrows(IllegalArgumentException.class, () -> new PlatformFeeConfig(
                1_000_000L, 1_000_000L, new BigDecimal("10.00"), new BigDecimal("5.00"), new BigDecimal("3.00"), 150_000L
        ));
        assertThrows(IllegalArgumentException.class, () -> new PlatformFeeConfig(
                100_000L, 1_000_000L, BigDecimal.ZERO, new BigDecimal("5.00"), new BigDecimal("3.00"), 150_000L
        ));
        assertThrows(IllegalArgumentException.class, () -> new PlatformFeeConfig(
                100_000L, 1_000_000L, new BigDecimal("100.01"), new BigDecimal("5.00"), new BigDecimal("3.00"), 150_000L
        ));
        assertThrows(IllegalArgumentException.class, () -> new PlatformFeeConfig(
                100_000L, 1_000_000L, new BigDecimal("10.00"), new BigDecimal("5.00"), new BigDecimal("3.00"), 0L
        ));
    }
}
