package com.nexacart.order.service;

import com.nexacart.config.NexaCartProperties;
import com.nexacart.order.repository.OrderRepository;
import com.nexacart.support.IntegrationTestBase;
import com.nexacart.support.PostgresLocks;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class OrderExpiryIntegrationTest extends IntegrationTestBase {

    private static final int EXPIRY_SECONDS = 3600;

    @Autowired
    private OrderRepository orderRepository;

    @Autowired
    private OrderService orderService;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Test
    void expiresOnlyDueUnpaidOrdersAndRestoresOnce() throws Exception {
        Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        Scenario due = createOrderScenario("due", now.minusSeconds(EXPIRY_SECONDS));
        Scenario fresh = createOrderScenario("fresh", now.minusSeconds(EXPIRY_SECONDS - 1));
        String paymentId = initiatePayment(due);

        expiryJob(0).expireBatch(now, 100);
        assertOrderStatus(due, "PENDING");

        OrderExpiryJob job = expiryJob(EXPIRY_SECONDS);
        job.expireBatch(now, 100);
        job.expireBatch(now, 100);
        assertOrderStatus(due, "CANCELLED");
        assertOrderStatus(fresh, "PENDING");
        assertThat(stock(due.productId())).isEqualTo(10);
        assertThat(stock(fresh.productId())).isEqualTo(9);
        assertThat(restockCount(due)).isEqualTo(1);
        assertThat(jdbcTemplate.queryForObject("""
                select performed_by_id from inventory_transactions where transaction_type = 'ORDER_RESTOCK'
                and reference_id = ? and reason = 'Unpaid order expired'
                """, UUID.class, due.orderId())).isNull();
        getJson("/api/v1/payments/" + paymentId, due.customer())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("FAILED"));
    }

    @Test
    void aFailedExpiryDoesNotStarveLaterOrders() throws Exception {
        Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        Scenario broken = createOrderScenario("broken", now.minusSeconds(EXPIRY_SECONDS + 1));
        Scenario due = createOrderScenario("later", now.minusSeconds(EXPIRY_SECONDS));
        jdbcTemplate.update("update inventory set quantity = ? where product_id = ?",
                Integer.MAX_VALUE, broken.productId());

        OrderExpiryJob job = expiryJob(EXPIRY_SECONDS);
        job.expireBatch(now, 1);
        assertOrderStatus(broken, "PENDING");
        assertOrderStatus(due, "PENDING");

        job.expireBatch(now, 1);
        assertOrderStatus(due, "CANCELLED");
        assertThat(restockCount(due)).isEqualTo(1);

        jdbcTemplate.update("update inventory set quantity = ? where product_id = ?",
                Integer.MAX_VALUE - 1, broken.productId());
        job.expireBatch(now, 1);
        job.expireBatch(now, 1);
        assertOrderStatus(broken, "CANCELLED");
        assertThat(restockCount(broken)).isEqualTo(1);
    }

    @Test
    void expiryAndCompletionSerializeAndLeaveAConsistentOrder() throws Exception {
        Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        Scenario scenario = createOrderScenario("race", now.minusSeconds(EXPIRY_SECONDS));
        String paymentId = initiatePayment(scenario);
        OrderExpiryJob job = expiryJob(EXPIRY_SECONDS);

        int completionStatus;
        try (var executor = Executors.newFixedThreadPool(2)) {
            var race = new TransactionTemplate(transactionManager).execute(transaction -> {
                jdbcTemplate.queryForObject("select id from orders where id = ? for update",
                        UUID.class, scenario.orderId());
                var expiry = executor.submit(() -> job.expireBatch(now, 100));
                var payment = executor.submit(() -> postJson(
                        "/api/v1/payments/" + paymentId + "/simulate", scenario.customer(),
                        Map.of("outcome", "SUCCESS")).andReturn());
                PostgresLocks.awaitTwoOrderLockWaiters(jdbcTemplate);
                return new ExpiryRace(expiry, payment);
            });
            assertThat(race).isNotNull();
            race.expiry().get(10, TimeUnit.SECONDS);
            completionStatus = race.payment().get(10, TimeUnit.SECONDS).getResponse().getStatus();
        }

        String actualStatus = jdbcTemplate.queryForObject("select status from orders where id = ?",
                String.class, scenario.orderId());
        if ("CONFIRMED".equals(actualStatus)) {
            assertThat(completionStatus).isEqualTo(200);
            getJson("/api/v1/payments/" + paymentId, scenario.customer())
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("SUCCEEDED"));
            assertThat(stock(scenario.productId())).isEqualTo(9);
            assertThat(restockCount(scenario)).isZero();
        } else {
            assertThat(actualStatus).isEqualTo("CANCELLED");
            assertThat(completionStatus).isEqualTo(409);
            getJson("/api/v1/payments/" + paymentId, scenario.customer())
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("FAILED"));
            assertThat(stock(scenario.productId())).isEqualTo(10);
            assertThat(restockCount(scenario)).isEqualTo(1);
        }
    }

    private OrderExpiryJob expiryJob(int expiry) {
        NexaCartProperties properties = new NexaCartProperties();
        properties.getOrders().setUnpaidExpirySeconds(expiry);
        return new OrderExpiryJob(orderRepository, orderService, properties);
    }

    private Scenario createOrderScenario(String key, Instant createdAt) throws Exception {
        String admin = createAdmin("expiry-admin-" + key + "@example.com");
        UUID category = createCategory(admin, "Expiry Category " + key);
        UUID product = createProduct(admin, category, "EXPIRY-" + key, "Expiry Product", "20.00", 10);
        String customer = registerCustomer("expiry-customer-" + key + "@example.com");
        UUID address = createAddress(customer);
        addToCart(customer, product, 1);
        UUID orderId = UUID.fromString(id(placeOrder(customer, "expiry-" + key, address)));
        jdbcTemplate.update("update orders set created_at = ? where id = ?", Timestamp.from(createdAt), orderId);
        return new Scenario(customer, product, orderId);
    }

    private String initiatePayment(Scenario scenario) throws Exception {
        return id(postJson("/api/v1/orders/" + scenario.orderId() + "/payments", scenario.customer(), Map.of())
                .andExpect(status().isCreated())
                .andReturn());
    }

    private void assertOrderStatus(Scenario scenario, String expected) throws Exception {
        getJson("/api/v1/orders/" + scenario.orderId(), scenario.customer())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value(expected));
    }

    private int restockCount(Scenario scenario) {
        return jdbcTemplate.queryForObject("""
                select count(*) from inventory_transactions where transaction_type = 'ORDER_RESTOCK'
                and reference_id = ?
                """, Integer.class, scenario.orderId());
    }

    private record ExpiryRace(Future<?> expiry, Future<MvcResult> payment) {
    }

    private record Scenario(String customer, UUID productId, UUID orderId) {
    }
}
