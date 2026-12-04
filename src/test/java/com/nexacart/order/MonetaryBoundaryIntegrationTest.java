package com.nexacart.order;

import com.nexacart.support.IntegrationTestBase;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class MonetaryBoundaryIntegrationTest extends IntegrationTestBase {

    @Test
    void maximumUnitPriceTimesMaximumQuantityCanBeOrderedAndPaid() throws Exception {
        String admin = createAdmin("money-admin@example.com");
        var category = createCategory(admin, "Money bounds");
        var product = createProduct(admin, category, "MAX-PRICE", "Maximum price", "9999999999.99", 1000);
        String customer = registerCustomer("money@example.com");
        var address = createAddress(customer);
        addToCart(customer, product, 1000);
        var order = placeOrder(customer, "maximum-price-quantity", address);
        UUID orderId = UUID.fromString(id(order));
        assertThat(decimal(order, "$.items[0].lineTotal")).isEqualByComparingTo("9999999999990.00");
        assertThat(decimal(order, "$.subtotal")).isEqualByComparingTo("9999999999990.00");
        assertThat(decimal(order, "$.totalAmount")).isEqualByComparingTo("9999999999990.00");
        assertThat(jdbcTemplate.queryForObject(
                "select line_total from order_items where order_id = ?", BigDecimal.class, orderId))
                .isEqualByComparingTo("9999999999990.00");
        var payment = postJson("/api/v1/orders/" + orderId + "/payments", customer, Map.of())
                .andExpect(status().isCreated()).andReturn();
        assertThat(jdbcTemplate.queryForObject(
                "select amount from payments where id = ?", BigDecimal.class, UUID.fromString(id(payment))))
                .isEqualByComparingTo("9999999999990.00");
        assertThat(jdbcTemplate.queryForObject("""
                select numeric_precision from information_schema.columns
                where table_schema = current_schema()
                    and table_name = 'order_items' and column_name = 'line_total'
                """, Integer.class)).isEqualTo(18);
    }

    @Test
    void oneCentOverSupportedOrderMaximumIsStableAndRollsBack() throws Exception {
        String admin = createAdmin("cap-admin@example.com");
        var category = createCategory(admin, "Order cap");
        var expensive = createProduct(admin, category, "CAP-PRICE", "Cap price", "9999999999.99", 2000);
        var extra = createProduct(admin, category, "CAP-EXTRA", "Extra", "9.99", 2);
        String customer = registerCustomer("cap@example.com");
        var address = createAddress(customer);
        addToCart(customer, expensive, 1000);
        addToCart(customer, extra, 1);
        var exact = placeOrder(customer, "exact-cap", address);
        assertThat(decimal(exact, "$.totalAmount")).isEqualByComparingTo("9999999999999.99");
        assertThat(jdbcTemplate.queryForObject(
                "select total_amount from orders where id = ?", BigDecimal.class, UUID.fromString(id(exact))))
                .isEqualByComparingTo("9999999999999.99");
        addToCart(customer, expensive, 1000);
        addToCart(customer, extra, 1);
        // Repricing between cart and checkout must still be checked on the server.
        putJson("/api/v1/admin/products/" + extra, admin, Map.of(
                "categoryId", category, "name", "Extra", "sku", "CAP-EXTRA", "price", "10.00", "status", "ACTIVE"))
                .andExpect(status().isOk());
        postOrder(customer, "over-cap", Map.of("addressId", address))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("ORDER_TOTAL_EXCEEDED"));
        assertThat(stock(expensive)).isEqualTo(1000);
        assertThat(jdbcTemplate.queryForObject("select count(*) from orders", Integer.class)).isEqualTo(1);
        assertThat(jdbcTemplate.queryForObject("select count(*) from cart_items", Integer.class)).isEqualTo(2);
    }
}
