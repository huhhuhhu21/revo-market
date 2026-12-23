package com.revo.backend.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class OrderTimeoutConfig {
    private final long purchaseRequestMinutes;
    private final long pickupDeadlineMinutes;
    private final long returnWindowMinutes;
    private final long returnSellerResponseMinutes;
    private final long returnHandoverMinutes;
    private final long autoCompleteMinutes;
    private final long codSettleMinutes;
    private final long paymentMinutes;
    private final long instantBuyPaymentMinutes;
    private final long vnpayLinkMinutes;

    public OrderTimeoutConfig(
            @Value("${app.timeout.purchase-request-minutes:2880}") long purchaseRequestMinutes,
            @Value("${app.timeout.pickup-deadline-minutes:2880}") long pickupDeadlineMinutes,
            @Value("${app.timeout.return-window-minutes:2880}") long returnWindowMinutes,
            @Value("${app.timeout.return-seller-response-minutes:1440}") long returnSellerResponseMinutes,
            @Value("${app.timeout.return-handover-minutes:2880}") long returnHandoverMinutes,
            @Value("${app.timeout.auto-complete-minutes:2880}") long autoCompleteMinutes,
            @Value("${app.timeout.cod-settle-minutes:4320}") long codSettleMinutes,
            @Value("${app.timeout.payment-minutes:720}") long paymentMinutes,
            @Value("${app.timeout.instant-buy-payment-minutes:15}") long instantBuyPaymentMinutes,
            @Value("${app.timeout.vnpay-link-minutes:15}") long vnpayLinkMinutes
    ) {
        this.purchaseRequestMinutes = requirePositive(purchaseRequestMinutes, "app.timeout.purchase-request-minutes");
        this.pickupDeadlineMinutes = requirePositive(pickupDeadlineMinutes, "app.timeout.pickup-deadline-minutes");
        this.returnWindowMinutes = requirePositive(returnWindowMinutes, "app.timeout.return-window-minutes");
        this.returnSellerResponseMinutes = requirePositive(
                returnSellerResponseMinutes,
                "app.timeout.return-seller-response-minutes"
        );
        this.returnHandoverMinutes = requirePositive(returnHandoverMinutes, "app.timeout.return-handover-minutes");
        this.autoCompleteMinutes = requirePositive(autoCompleteMinutes, "app.timeout.auto-complete-minutes");
        this.codSettleMinutes = requirePositive(codSettleMinutes, "app.timeout.cod-settle-minutes");
        this.paymentMinutes = requirePositive(paymentMinutes, "app.timeout.payment-minutes");
        this.instantBuyPaymentMinutes = requirePositive(
                instantBuyPaymentMinutes,
                "app.timeout.instant-buy-payment-minutes"
        );
        this.vnpayLinkMinutes = requirePositive(
                vnpayLinkMinutes,
                "app.timeout.vnpay-link-minutes"
        );
    }

    private static long requirePositive(long value, String propertyName) {
        if (value <= 0) {
            throw new IllegalArgumentException(propertyName + " must be > 0, got: " + value);
        }
        return value;
    }

    public long getPurchaseRequestMinutes() { return purchaseRequestMinutes; }
    public long getPickupDeadlineMinutes() { return pickupDeadlineMinutes; }
    public long getReturnWindowMinutes() { return returnWindowMinutes; }
    public long getReturnSellerResponseMinutes() { return returnSellerResponseMinutes; }
    public long getReturnHandoverMinutes() { return returnHandoverMinutes; }
    public long getAutoCompleteMinutes() { return autoCompleteMinutes; }
    public long getCodSettleMinutes() { return codSettleMinutes; }

    public long getPaymentMinutes() {
        return paymentMinutes;
    }

    public long getInstantBuyPaymentMinutes() {
        return instantBuyPaymentMinutes;
    }

    public long getVnpayLinkMinutes() {
        return vnpayLinkMinutes;
    }

    public static String formatDuration(long minutes) {
        if (minutes >= 60 && minutes % 60 == 0) {
            return (minutes / 60) + " giờ";
        }
        if (minutes > 60) {
            return (minutes / 60) + " giờ " + (minutes % 60) + " phút";
        }
        return minutes + " phút";
    }
}