package rs.milutinovic.carservice.workorder;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * Drives the full customer -> vehicle -> work order -> invoice lifecycle
 * through the real REST endpoints (H2, no mocks) to prove the layers wire
 * together correctly, not just each one in isolation.
 */
@SpringBootTest
@AutoConfigureMockMvc
class WorkOrderFlowIntegrationTest {

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private ObjectMapper objectMapper;

    @Test
    void splitCostsCalculateServerSideAndIgnoreCalculatedTotals() throws Exception {
        long customerId = createCustomer("split-costs@example.com", "SPL1");
        long vehicleId = createVehicle(customerId, "2T1BURHE0JC223456", "NS457CD");
        long serviceTypeId = createServiceType("OIL-CHANGE-SPLIT", 45.00);
        long workOrderId = createWorkOrder(vehicleId);

        mockMvc.perform(post("/api/work-orders/{id}/items", workOrderId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"serviceTypeId": %d, "quantity": 3,
                                 "partsCost": 20.00, "labourCost": 30.50,
                                 "unitPrice": 1.00, "lineTotal": 1.00}
                                """.formatted(serviceTypeId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].partsCost").value(20.00))
                .andExpect(jsonPath("$.items[0].labourCost").value(30.50))
                .andExpect(jsonPath("$.items[0].unitPrice").value(50.50))
                .andExpect(jsonPath("$.items[0].lineTotal").value(151.50))
                .andExpect(jsonPath("$.runningTotal").value(151.50));
    }

    @Test
    void itemCostAndQuantityValidationRulesAreEnforced() throws Exception {
        long customerId = createCustomer("item-validation@example.com", "VAL1");
        long vehicleId = createVehicle(customerId, "2T1BURHE0JC323456", "NS458CD");
        long serviceTypeId = createServiceType("OIL-CHANGE-VALIDATION", 45.00);
        long workOrderId = createWorkOrder(vehicleId);

        assertBadRequest(workOrderId,
                "{\"serviceTypeId\": %d, \"quantity\": 0, \"partsCost\": 10.00, \"labourCost\": 20.00}"
                        .formatted(serviceTypeId));
        assertBadRequest(workOrderId,
                "{\"serviceTypeId\": %d, \"quantity\": 1, \"partsCost\": 10.00}"
                        .formatted(serviceTypeId));
        assertBadRequest(workOrderId,
                "{\"serviceTypeId\": %d, \"quantity\": 1, \"labourCost\": 10.00}"
                        .formatted(serviceTypeId));
        assertBadRequest(workOrderId,
                "{\"serviceTypeId\": %d, \"quantity\": 1, \"partsCost\": -1.00, \"labourCost\": 10.00}"
                        .formatted(serviceTypeId));
        assertBadRequest(workOrderId,
                "{\"serviceTypeId\": %d, \"quantity\": 1, \"partsCost\": 10.00, \"labourCost\": -1.00}"
                        .formatted(serviceTypeId));
        assertBadRequest(workOrderId,
                "{\"serviceTypeId\": %d, \"quantity\": 1, \"partsCost\": 10.001, \"labourCost\": 10.00}"
                        .formatted(serviceTypeId));
        assertBadRequest(workOrderId,
                "{\"serviceTypeId\": %d, \"quantity\": 1, \"partsCost\": 10.00, \"labourCost\": 10.001}"
                        .formatted(serviceTypeId));
    }

    @Test
    void fullLifecycle_receivedToInvoicePaid() throws Exception {
        long customerId = createCustomer();
        long vehicleId = createVehicle(customerId);
        long mechanicId = createMechanic();
        long serviceTypeId = createServiceType();
        long workOrderId = createWorkOrder(vehicleId);

        // add two oil changes at 45.00 each -> running total 90.00
        mockMvc.perform(post("/api/work-orders/{id}/items", workOrderId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"serviceTypeId\": %d, \"quantity\": 2}".formatted(serviceTypeId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.runningTotal").value(90.00));

        // can't complete before starting
        mockMvc.perform(post("/api/work-orders/{id}/status", workOrderId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\": \"COMPLETED\"}"))
                .andExpect(status().isUnprocessableEntity());

        mockMvc.perform(post("/api/work-orders/{id}/mechanic", workOrderId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"mechanicId\": %d}".formatted(mechanicId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.mechanicId").value(mechanicId));

        mockMvc.perform(post("/api/work-orders/{id}/status", workOrderId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\": \"IN_PROGRESS\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("IN_PROGRESS"))
                .andExpect(jsonPath("$.startedAt").isNotEmpty());

        // invoicing before completion is rejected
        mockMvc.perform(post("/api/work-orders/{id}/invoice", workOrderId))
                .andExpect(status().isUnprocessableEntity());

        mockMvc.perform(post("/api/work-orders/{id}/status", workOrderId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\": \"COMPLETED\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"));

        String invoiceLocation = mockMvc.perform(post("/api/work-orders/{id}/invoice", workOrderId))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.totalAmount").value(90.00))
                .andExpect(jsonPath("$.paid").value(false))
                .andReturn().getResponse().getHeader("Location");
        long invoiceId = idFromLocation(invoiceLocation);

        // an already-invoiced work order cannot be invoiced again
        mockMvc.perform(post("/api/work-orders/{id}/invoice", workOrderId))
                .andExpect(status().isConflict());

        mockMvc.perform(post("/api/invoices/{id}/pay", invoiceId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paid").value(true))
                .andExpect(jsonPath("$.paidAt").isNotEmpty());

        // a terminal work order cannot move anywhere else
        mockMvc.perform(post("/api/work-orders/{id}/status", workOrderId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\": \"RECEIVED\"}"))
                .andExpect(status().isUnprocessableEntity());
    }

    private long createCustomer() throws Exception {
        String payload = """
                {"firstName": "Jovana", "lastName": "Jovanovic", "email": "jovana.flow@example.com",
                 "phone": "+381609998877", "address": null}
                """;
        return postAndGetId("/api/customers", payload);
    }

    private long createVehicle(long customerId) throws Exception {
        String payload = """
                {"customerId": %d, "make": "Toyota", "model": "Corolla", "year": 2020,
                 "vin": "2T1BURHE0JC123456", "licensePlate": "NS456CD"}
                """.formatted(customerId);
        return postAndGetId("/api/vehicles", payload);
    }

    private long createMechanic() throws Exception {
        String payload = """
                {"firstName": "Dragan", "lastName": "Dragic", "specialization": "GENERAL", "active": true}
                """;
        return postAndGetId("/api/mechanics", payload);
    }

    private long createServiceType() throws Exception {
        String payload = """
                {"code": "OIL-CHANGE-FLOW", "name": "Oil Change", "description": "Engine oil replacement",
                 "basePrice": 45.00, "estimatedMinutes": 30}
                """;
        return postAndGetId("/api/service-types", payload);
    }

    private long createWorkOrder(long vehicleId) throws Exception {
        String payload = "{\"vehicleId\": %d, \"notes\": \"routine service\"}".formatted(vehicleId);
        return postAndGetId("/api/work-orders", payload);
    }

    private long createCustomer(String email, String suffix) throws Exception {
        String payload = """
                {"firstName": "Test", "lastName": "Customer", "email": "%s",
                 "phone": "+38160999%s", "address": null}
                """.formatted(email, suffix);
        return postAndGetId("/api/customers", payload);
    }

    private long createVehicle(long customerId, String vin, String plate) throws Exception {
        String payload = """
                {"customerId": %d, "make": "Toyota", "model": "Corolla", "year": 2020,
                 "vin": "%s", "licensePlate": "%s"}
                """.formatted(customerId, vin, plate);
        return postAndGetId("/api/vehicles", payload);
    }

    private long createServiceType(String code, double price) throws Exception {
        String payload = """
                {"code": "%s", "name": "Test Service", "description": "Test",
                 "basePrice": %s, "estimatedMinutes": 30}
                """.formatted(code, price);
        return postAndGetId("/api/service-types", payload);
    }

    private void assertBadRequest(long workOrderId, String payload) throws Exception {
        mockMvc.perform(post("/api/work-orders/{id}/items", workOrderId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isBadRequest());
    }

    private long postAndGetId(String url, String jsonPayload) throws Exception {
        MvcResult result = mockMvc.perform(post(url)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(jsonPayload))
                .andExpect(status().isCreated())
                .andReturn();
        String location = result.getResponse().getHeader("Location");
        assertThat(location).isNotNull();
        return idFromLocation(location);
    }

    private long idFromLocation(String location) {
        return Long.parseLong(location.substring(location.lastIndexOf('/') + 1));
    }
}
