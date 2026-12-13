package com.revo.backend.location.service;

import com.revo.backend.auth.repository.UserRepository;
import com.revo.backend.listing.repository.ListingRepository;
import com.revo.backend.location.config.ShippingPricingConfig;
import com.revo.backend.location.entity.ServiceWard;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ShippingFeeServiceTest {

    private final ShippingPricingConfig pricingConfig = new ShippingPricingConfig(
            15_000L,
            25_000L,
            35_000L
    );

    private final ShippingFeeService service = new ShippingFeeService(
            pricingConfig,
            mock(LocationService.class),
            mock(ListingRepository.class),
            mock(UserRepository.class)
    );

    @Test
    void shouldChargeSameWardFeeForIdenticalWardId() {
        ServiceWard innerWard = mockWard(1L, ServiceWard.ShippingZone.INNER);
        ServiceWard sameInnerWard = mockWard(1L, ServiceWard.ShippingZone.INNER);
        ServiceWard outerWard = mockWard(80L, ServiceWard.ShippingZone.OUTER);
        ServiceWard sameOuterWard = mockWard(80L, ServiceWard.ShippingZone.OUTER);

        assertEquals(15_000L, service.calculateFee(innerWard, sameInnerWard));
        assertEquals(15_000L, service.calculateFee(outerWard, sameOuterWard));
    }

    @Test
    void shouldChargeInnerFeeForTwoDifferentInnerWards() {
        ServiceWard benThanh = mockWard(3L, ServiceWard.ShippingZone.INNER);
        ServiceWard thuDuc = mockWard(69L, ServiceWard.ShippingZone.INNER);

        assertEquals(25_000L, service.calculateFee(benThanh, thuDuc));
    }

    @Test
    void shouldChargeOuterFeeWhenAnySideIsOuterAndDifferentWard() {
        ServiceWard innerWard = mockWard(3L, ServiceWard.ShippingZone.INNER);
        ServiceWard cuChi = mockWard(90L, ServiceWard.ShippingZone.OUTER);
        ServiceWard canGio = mockWard(88L, ServiceWard.ShippingZone.OUTER);

        assertEquals(35_000L, service.calculateFee(innerWard, cuChi));
        assertEquals(35_000L, service.calculateFee(cuChi, innerWard));
        assertEquals(35_000L, service.calculateFee(cuChi, canGio));
    }

    @Test
    void shouldFailFastOnInvalidShippingPricingConfig() {
        assertThrows(IllegalArgumentException.class, () -> new ShippingPricingConfig(0L, 25_000L, 35_000L));
        assertThrows(IllegalArgumentException.class, () -> new ShippingPricingConfig(15_000L, -1L, 35_000L));
        assertThrows(IllegalArgumentException.class, () -> new ShippingPricingConfig(15_000L, 25_000L, 0L));
    }

    private static ServiceWard mockWard(Long id, ServiceWard.ShippingZone zone) {
        ServiceWard ward = mock(ServiceWard.class);
        when(ward.getId()).thenReturn(id);
        when(ward.getZone()).thenReturn(zone);
        return ward;
    }
}
