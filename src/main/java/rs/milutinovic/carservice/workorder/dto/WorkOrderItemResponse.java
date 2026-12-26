package rs.milutinovic.carservice.workorder.dto;

import rs.milutinovic.carservice.workorder.WorkOrderItem;

import java.math.BigDecimal;

public record WorkOrderItemResponse(
        Long id,
        Long serviceTypeId,
        String serviceTypeName,
        Integer quantity,
        BigDecimal unitPrice,
        BigDecimal partsCost,
        BigDecimal labourCost,
        BigDecimal lineTotal
) {
    public static WorkOrderItemResponse from(WorkOrderItem item) {
        return new WorkOrderItemResponse(
                item.getId(),
                item.getServiceType().getId(),
                item.getServiceType().getName(),
                item.getQuantity(),
                item.getUnitPrice(),
                item.getPartsCost(),
                item.getLabourCost(),
                item.getLineTotal()
        );
    }
}
