package com.revo.backend.order.controller;

import com.revo.backend.common.exception.BusinessException;
import com.revo.backend.common.exception.ErrorCode;
import com.revo.backend.common.exception.GlobalExceptionHandler;
import com.revo.backend.common.web.RequestIdFilter;
import com.revo.backend.order.dto.AdminPickupFailedRequest;
import com.revo.backend.order.dto.AdminPickupResponse;
import com.revo.backend.order.dto.OrderDetailResponse;
import com.revo.backend.order.entity.CodStatus;
import com.revo.backend.order.entity.OrderStatus;
import com.revo.backend.order.service.ShipperDeliveryService;
import com.revo.backend.order.service.ShipperOrderService;
import com.revo.backend.order.service.ShipperPickupService;
import com.revo.backend.order.service.ShipperReturnShippingService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.MethodParameter;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class AdminPickupControllerTest {

    private ShipperPickupService pickupService;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        pickupService = mock(ShipperPickupService.class);
        Jwt shipperJwt = new Jwt(
                "mock-token",
                Instant.now(),
                Instant.now().plusSeconds(3600),
                Map.of("alg", "HS256"),
                Map.of("sub", "1", "role", "SHIPPER")
        );

        mockMvc = MockMvcBuilders
                .standaloneSetup(new ShipperOrderController(
                        mock(ShipperOrderService.class),
                        pickupService,
                        mock(ShipperDeliveryService.class),
                        mock(ShipperReturnShippingService.class)
                ))
                .setControllerAdvice(new GlobalExceptionHandler())
                .addFilters(new RequestIdFilter())
                .setCustomArgumentResolvers(new HandlerMethodArgumentResolver() {
                    @Override
                    public boolean supportsParameter(MethodParameter parameter) {
                        return Jwt.class.isAssignableFrom(parameter.getParameterType());
                    }

                    @Override
                    public Object resolveArgument(
                            MethodParameter parameter,
                            ModelAndViewContainer mavContainer,
                            NativeWebRequest webRequest,
                            WebDataBinderFactory binderFactory
                    ) {
                        return shipperJwt;
                    }
                })
                .build();
    }

    @Test
    void shouldReturn200WhenPickupFailedSucceeds() throws Exception {
        OffsetDateTime now = OffsetDateTime.of(2026, 12, 15, 4, 30, 0, 0, ZoneOffset.UTC);
        AdminPickupResponse stub = new AdminPickupResponse(
                1041L,
                12L,
                4L,
                1L,
                OrderStatus.CANCELED,
                CodStatus.REFUNDED,
                4_850_000L,
                null,
                null,
                false,
                now.minusHours(2),
                now,
                List.of(
                        new OrderDetailResponse.ShippingEvent("PICKUP_FAILED", now, now, "SHIPPER"),
                        new OrderDetailResponse.ShippingEvent("ORDER_CANCELED", now, now, "SHIPPER")
                )
        );
        when(pickupService.markPickupFailed(eq(1L), eq("1041"), any(AdminPickupFailedRequest.class)))
                .thenReturn(stub);

        String body = """
                {
                  "actualAt": "2026-12-15T04:30:00Z",
                  "reason": "Người bán không nghe máy 3 lần liên tiếp"
                }
                """;

        mockMvc.perform(post("/api/v1/shipper/orders/1041/pickup-failed")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(1041))
                .andExpect(jsonPath("$.shipperId").value(1))
                .andExpect(jsonPath("$.status").value("CANCELED"))
                .andExpect(jsonPath("$.codStatus").value("REFUNDED"))
                .andExpect(jsonPath("$.shippingTimeline[0].eventType").value("PICKUP_FAILED"))
                .andExpect(jsonPath("$.shippingTimeline[1].eventType").value("ORDER_CANCELED"))
                .andExpect(header().exists("X-Request-ID"));
    }

    @Test
    void shouldReturn400WhenPickupFailedRequestInvalid() throws Exception {
        String body = """
                {
                  "actualAt": null,
                  "reason": "   "
                }
                """;

        mockMvc.perform(post("/api/v1/shipper/orders/1041/pickup-failed")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("VALIDATION_ERROR"));
    }

    @Test
    void shouldReturn409WhenOrderNotReadyForPickup() throws Exception {
        when(pickupService.markPickupFailed(eq(1L), eq("1041"), any(AdminPickupFailedRequest.class)))
                .thenThrow(new BusinessException(ErrorCode.ORDER_NOT_READY_FOR_PICKUP));

        String body = """
                {
                  "actualAt": "2026-12-15T04:30:00Z",
                  "reason": "Không liên hệ được người bán"
                }
                """;

        mockMvc.perform(post("/api/v1/shipper/orders/1041/pickup-failed")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("ORDER_NOT_READY_FOR_PICKUP"));
    }
}
