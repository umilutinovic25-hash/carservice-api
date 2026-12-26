package rs.milutinovic.carservice.workorder;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import rs.milutinovic.carservice.common.exception.InvalidStateException;
import rs.milutinovic.carservice.common.exception.ResourceNotFoundException;
import rs.milutinovic.carservice.mechanic.Mechanic;
import rs.milutinovic.carservice.mechanic.MechanicRepository;
import rs.milutinovic.carservice.mechanic.Specialization;
import rs.milutinovic.carservice.servicecatalog.ServiceType;
import rs.milutinovic.carservice.servicecatalog.ServiceTypeRepository;
import rs.milutinovic.carservice.vehicle.Vehicle;
import rs.milutinovic.carservice.vehicle.VehicleRepository;
import rs.milutinovic.carservice.workorder.dto.AddItemRequest;
import rs.milutinovic.carservice.workorder.dto.CreateWorkOrderRequest;

import java.math.BigDecimal;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class WorkOrderServiceTest {

    @Mock
    private WorkOrderRepository workOrderRepository;
    @Mock
    private VehicleRepository vehicleRepository;
    @Mock
    private MechanicRepository mechanicRepository;
    @Mock
    private ServiceTypeRepository serviceTypeRepository;

    @InjectMocks
    private WorkOrderService workOrderService;

    private Vehicle vehicle;
    private Mechanic mechanic;
    private ServiceType serviceType;

    @BeforeEach
    void setUp() {
        vehicle = Vehicle.builder().id(1L).build();
        mechanic = Mechanic.builder().id(2L).specialization(Specialization.GENERAL).active(true).build();
        serviceType = ServiceType.builder().id(3L).code("OIL-CHANGE").name("Oil Change")
                .basePrice(new BigDecimal("45.00")).estimatedMinutes(30).build();
        // save() is called by every mutating path under test; stub it once here to
        // return whatever entity it was given, mirroring JPA's persist-and-return contract.
        lenient().when(workOrderRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
    }

    @Test
    void createLoadsVehicleAndPersistsNewWorkOrder() {
        when(vehicleRepository.findById(1L)).thenReturn(Optional.of(vehicle));

        WorkOrder created = workOrderService.create(new CreateWorkOrderRequest(1L, "noisy brakes"));

        assertThat(created.getVehicle()).isSameAs(vehicle);
        assertThat(created.getNotes()).isEqualTo("noisy brakes");
        assertThat(created.getStatus()).isEqualTo(WorkOrderStatus.RECEIVED);
        verify(workOrderRepository).save(created);
    }

    @Test
    void createThrowsWhenVehicleMissing() {
        when(vehicleRepository.findById(99L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> workOrderService.create(new CreateWorkOrderRequest(99L, null)))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void assignMechanicRejectsInactiveMechanic() {
        WorkOrder workOrder = WorkOrder.builder().id(1L).vehicle(vehicle).build();
        mechanic.setActive(false);
        when(workOrderRepository.findById(1L)).thenReturn(Optional.of(workOrder));
        when(mechanicRepository.findById(2L)).thenReturn(Optional.of(mechanic));

        assertThatThrownBy(() -> workOrderService.assignMechanic(1L, 2L))
                .isInstanceOf(InvalidStateException.class)
                .hasMessageContaining("not active");
    }

    @Test
    void assignMechanicRejectsWhenWorkOrderTerminal() {
        WorkOrder workOrder = WorkOrder.builder().id(1L).vehicle(vehicle).status(WorkOrderStatus.CANCELLED).build();
        when(workOrderRepository.findById(1L)).thenReturn(Optional.of(workOrder));
        when(mechanicRepository.findById(2L)).thenReturn(Optional.of(mechanic));

        assertThatThrownBy(() -> workOrderService.assignMechanic(1L, 2L))
                .isInstanceOf(InvalidStateException.class);
    }

    @Test
    void addItemAttachesSnapshotPricedLineToWorkOrder() {
        WorkOrder workOrder = WorkOrder.builder().id(1L).vehicle(vehicle).build();
        when(workOrderRepository.findById(1L)).thenReturn(Optional.of(workOrder));
        when(serviceTypeRepository.findById(3L)).thenReturn(Optional.of(serviceType));

        WorkOrder result = workOrderService.addItem(1L, new AddItemRequest(3L, 3));

        assertThat(result.getItems()).hasSize(1);
        assertThat(result.getItems().get(0).getLineTotal()).isEqualByComparingTo("135.00");
    }

    @Test
    void addSplitItemCalculatesUnitAndLineTotalsOnServer() {
        WorkOrder workOrder = WorkOrder.builder().id(1L).vehicle(vehicle).build();
        when(workOrderRepository.findById(1L)).thenReturn(Optional.of(workOrder));
        when(serviceTypeRepository.findById(3L)).thenReturn(Optional.of(serviceType));

        WorkOrder result = workOrderService.addItem(1L, new AddItemRequest(
                3L, 2, new BigDecimal("15.25"), new BigDecimal("29.75")));

        WorkOrderItem item = result.getItems().get(0);
        assertThat(item.getPartsCost()).isEqualByComparingTo("15.25");
        assertThat(item.getLabourCost()).isEqualByComparingTo("29.75");
        assertThat(item.getUnitPrice()).isEqualByComparingTo("45.00");
        assertThat(item.getLineTotal()).isEqualByComparingTo("90.00");
    }

    @Test
    void addItemRejectsOnlyOneSplitCost() {
        WorkOrder workOrder = WorkOrder.builder().id(1L).vehicle(vehicle).build();
        when(workOrderRepository.findById(1L)).thenReturn(Optional.of(workOrder));
        when(serviceTypeRepository.findById(3L)).thenReturn(Optional.of(serviceType));

        assertThatThrownBy(() -> workOrderService.addItem(1L,
                new AddItemRequest(3L, 1, new BigDecimal("10.00"), null)))
                .isInstanceOf(InvalidStateException.class)
                .hasMessageContaining("supplied together");
        assertThatThrownBy(() -> workOrderService.addItem(1L,
                new AddItemRequest(3L, 1, null, new BigDecimal("10.00")))
        ).isInstanceOf(InvalidStateException.class)
                .hasMessageContaining("supplied together");
    }

    @Test
    void changeStatusDelegatesToEntityStateMachine() {
        WorkOrder workOrder = WorkOrder.builder().id(1L).vehicle(vehicle).mechanic(mechanic).build();
        when(workOrderRepository.findById(1L)).thenReturn(Optional.of(workOrder));

        WorkOrder result = workOrderService.changeStatus(1L, WorkOrderStatus.IN_PROGRESS);

        assertThat(result.getStatus()).isEqualTo(WorkOrderStatus.IN_PROGRESS);
    }
}
