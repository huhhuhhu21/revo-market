
package com.revo.backend.order.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record RejectReturnRequest(
        @NotBlank @Size(max = 2000) String reason
) {}
