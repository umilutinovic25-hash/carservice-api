package rs.milutinovic.carservice.workorder;

import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import rs.milutinovic.carservice.common.exception.InvalidStateException;
import rs.milutinovic.carservice.common.exception.ResourceNotFoundException;
import rs.milutinovic.carservice.mechanic.Mechanic;
import rs.milutinovic.carservice.mechanic.MechanicRepository;
import rs.milutinovic.carservice.servicecatalog.ServiceType;
import rs.milutinovic.carservice.servicecatalog.ServiceTypeRepository;
import rs.milutinovic.carservice.vehicle.Vehicle;
import rs.milutinovic.carservice.vehicle.VehicleRepository;
import rs.milutinovic.carservice.workorder.dto.AddItemRequest;
import rs.milutinovic.carservice.workorder.dto.CreateWorkOrderRequest;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class WorkOrderService {

    private final WorkOrderRepository workOrderRepository;
    private final VehicleRepository vehicleRepository;
    private final MechanicRepository mechanicRepository;
    private final ServiceTypeRepository serviceTypeRepository;

    @Transactional
    public WorkOrder create(CreateWorkOrderRequest request) {
        Vehicle vehicle = vehicleRepository.findById(request.vehicleId())
                .orElseThrow(() -> new ResourceNotFoundException("Vehicle", request.vehicleId()));
        WorkOrder workOrder = WorkOrder.builder()
                .vehicle(vehicle)
                .notes(request.notes())
                .build();
        return workOrderRepository.save(workOrder);
    }

    public WorkOrder getById(Long id) {
        return workOrderRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("WorkOrder", id));
    }

    public Page<WorkOrder> list(WorkOrderStatus status, Pageable pageable) {
        return status != null
                ? workOrderRepository.findByStatus(status, pageable)
                : workOrderRepository.findAll(pageable);
    }

    @Transactional
    public WorkOrder assignMechanic(Long workOrderId, Long mechanicId) {
        WorkOrder workOrder = getById(workOrderId);
        Mechanic mechanic = mechanicRepository.findById(mechanicId)
                .orElseThrow(() -> new ResourceNotFoundException("Mechanic", mechanicId));
        if (!mechanic.isActive()) {
            throw new InvalidStateException("Mechanic " + mechanicId + " is not active");
        }
        if (workOrder.getStatus().isTerminal()) {
            throw new InvalidStateException(
                    "Cannot reassign mechanic on work order " + workOrderId + " in status " + workOrder.getStatus());
        }
        workOrder.setMechanic(mechanic);
        return workOrder;
    }

    @Transactional
    public WorkOrder addItem(Long workOrderId, AddItemRequest request) {
        WorkOrder workOrder = getById(workOrderId);
        ServiceType serviceType = serviceTypeRepository.findById(request.serviceTypeId())
                .orElseThrow(() -> new ResourceNotFoundException("ServiceType", request.serviceTypeId()));
        if ((request.partsCost() == null) != (request.labourCost() == null)) {
            throw new InvalidStateException("partsCost and labourCost must be supplied together");
        }
        WorkOrderItem item = request.partsCost() == null
                ? WorkOrderItem.of(serviceType, request.quantity())
                : WorkOrderItem.of(serviceType, request.quantity(), request.partsCost(), request.labourCost());
        workOrder.addItem(item);
        return workOrder;
    }

    @Transactional
    public WorkOrder removeItem(Long workOrderId, Long itemId) {
        WorkOrder workOrder = getById(workOrderId);
        WorkOrderItem item = workOrder.getItems().stream()
                .filter(i -> i.getId().equals(itemId))
                .findFirst()
                .orElseThrow(() -> new ResourceNotFoundException("WorkOrderItem", itemId));
        workOrder.removeItem(item);
        return workOrder;
    }

    @Transactional
    public WorkOrder changeStatus(Long workOrderId, WorkOrderStatus target) {
        WorkOrder workOrder = getById(workOrderId);
        workOrder.transitionTo(target);
        return workOrder;
    }
}
