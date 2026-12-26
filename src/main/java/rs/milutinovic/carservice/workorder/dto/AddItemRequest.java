package rs.milutinovic.carservice.workorder.dto;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;

public record AddItemRequest(
        @NotNull Long serviceTypeId,
        @NotNull @Min(1) Integer quantity,
        @DecimalMin(value = "0.0", inclusive = true) @Digits(integer = 8, fraction = 2) BigDecimal partsCost,
        @DecimalMin(value = "0.0", inclusive = true) @Digits(integer = 8, fraction = 2) BigDecimal labourCost
) {
    public AddItemRequest(Long serviceTypeId, Integer quantity) {
        this(serviceTypeId, quantity, null, null);
    }

    @AssertTrue(message = "partsCost and labourCost must be supplied together")
    @JsonIgnore
    public boolean isCostsPairValid() {
        return (partsCost == null) == (labourCost == null);
    }
}
