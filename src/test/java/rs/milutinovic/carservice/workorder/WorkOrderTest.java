package rs.milutinovic.carservice.workorder;

import org.junit.jupiter.api.Test;
import rs.milutinovic.carservice.common.exception.InvalidStateException;
import rs.milutinovic.carservice.mechanic.Mechanic;
import rs.milutinovic.carservice.mechanic.Specialization;
import rs.milutinovic.carservice.servicecatalog.ServiceType;
import rs.milutinovic.carservice.vehicle.Vehicle;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class WorkOrderTest {

    private WorkOrder newWorkOrder() {
        return WorkOrder.builder().id(1L).vehicle(Vehicle.builder().id(10L).build()).build();
    }

    private ServiceType oilChange() {
        return ServiceType.builder().id(5L).code("OIL-CHANGE").name("Oil Change")
                .basePrice(new BigDecimal("45.00")).estimatedMinutes(30).build();
    }

    private Mechanic mechanic() {
        return Mechanic.builder().id(2L).firstName("Nikola").lastName("Petrovic")
                .specialization(Specialization.GENERAL).active(true).build();
    }

    @Test
    void cannotStartWithoutMechanicAssigned() {
        WorkOrder wo = newWorkOrder();
        assertThatThrownBy(() -> wo.transitionTo(WorkOrderStatus.IN_PROGRESS))
                .isInstanceOf(InvalidStateException.class)
                .hasMessageContaining("mechanic must be assigned");
    }

    @Test
    void cannotCompleteWithNoItems() {
        WorkOrder wo = newWorkOrder();
        wo.setMechanic(mechanic());
        wo.transitionTo(WorkOrderStatus.IN_PROGRESS);

        assertThatThrownBy(() -> wo.transitionTo(WorkOrderStatus.COMPLETED))
                .isInstanceOf(InvalidStateException.class)
                .hasMessageContaining("no service items");
    }

    @Test
    void happyPathReceivedToInProgressToCompletedStampsTimestamps() {
        WorkOrder wo = newWorkOrder();
        wo.setMechanic(mechanic());
        wo.addItem(WorkOrderItem.of(oilChange(), 1));

        assertThat(wo.getStartedAt()).isNull();
        wo.transitionTo(WorkOrderStatus.IN_PROGRESS);
        assertThat(wo.getStatus()).isEqualTo(WorkOrderStatus.IN_PROGRESS);
        assertThat(wo.getStartedAt()).isNotNull();

        assertThat(wo.getCompletedAt()).isNull();
        wo.transitionTo(WorkOrderStatus.COMPLETED);
        assertThat(wo.getStatus()).isEqualTo(WorkOrderStatus.COMPLETED);
        assertThat(wo.getCompletedAt()).isNotNull();
    }

    @Test
    void cannotAddItemsOnceTerminal() {
        WorkOrder wo = newWorkOrder();
        wo.setMechanic(mechanic());
        wo.addItem(WorkOrderItem.of(oilChange(), 1));
        wo.transitionTo(WorkOrderStatus.IN_PROGRESS);
        wo.transitionTo(WorkOrderStatus.COMPLETED);

        assertThatThrownBy(() -> wo.addItem(WorkOrderItem.of(oilChange(), 1)))
                .isInstanceOf(InvalidStateException.class);
    }

    @Test
    void addItemSnapshotsPriceAndComputesLineTotal() {
        WorkOrder wo = newWorkOrder();
        WorkOrderItem item = WorkOrderItem.of(oilChange(), 2);
        wo.addItem(item);

        assertThat(item.getUnitPrice()).isEqualByComparingTo("45.00");
        assertThat(item.getPartsCost()).isNull();
        assertThat(item.getLabourCost()).isNull();
        assertThat(item.getLineTotal()).isEqualByComparingTo("90.00");
        assertThat(item.getWorkOrder()).isSameAs(wo);
        assertThat(wo.getItems()).containsExactly(item);
    }

    @Test
    void splitCostsArePerUnitAndComputeServerSide() {
        WorkOrder wo = newWorkOrder();
        WorkOrderItem item = WorkOrderItem.of(
                oilChange(), 3, new BigDecimal("20.00"), new BigDecimal("30.50"));
        wo.addItem(item);

        assertThat(item.getPartsCost()).isEqualByComparingTo("20.00");
        assertThat(item.getLabourCost()).isEqualByComparingTo("30.50");
        assertThat(item.getUnitPrice()).isEqualByComparingTo("50.50");
        assertThat(item.getLineTotal()).isEqualByComparingTo("151.50");
    }

    @Test
    void invalidDirectTransitionIsRejected() {
        WorkOrder wo = newWorkOrder();
        assertThatThrownBy(() -> wo.transitionTo(WorkOrderStatus.COMPLETED))
                .isInstanceOf(InvalidStateException.class)
                .hasMessageContaining("Cannot move work order");
    }
}
