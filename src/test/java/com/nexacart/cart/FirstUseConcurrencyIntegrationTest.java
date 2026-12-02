package com.nexacart.cart;

import com.nexacart.address.dto.AddressRequest;
import com.nexacart.address.service.AddressService;
import com.nexacart.cart.dto.AddCartItemRequest;
import com.nexacart.cart.service.CartService;
import com.nexacart.support.ConcurrentCalls;
import com.nexacart.support.IntegrationTestBase;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import static org.assertj.core.api.Assertions.assertThat;

class FirstUseConcurrencyIntegrationTest extends IntegrationTestBase {

    @Autowired
    private CartService cartService;
    @Autowired
    private AddressService addressService;

    @Test
    void concurrentFirstReadsCreateExactlyOneCart() throws Exception {
        var customer = userId(registerCustomer("first-cart@example.com"));
        var outcomes = ConcurrentCalls.run(() -> cartService.getCart(customer), () -> cartService.getCart(customer));
        assertThat(outcomes).allSatisfy(outcome -> assertThat(outcome.error()).isNull());
        assertThat(outcomes.getFirst().value().id()).isEqualTo(outcomes.getLast().value().id());
        assertThat(jdbcTemplate.queryForObject("select count(*) from carts", Integer.class)).isEqualTo(1);
    }

    @Test
    void concurrentFirstAddsCreateOneCartAndDoNotLoseQuantities() throws Exception {
        String admin = createAdmin("first-add-admin@example.com");
        var category = createCategory(admin, "Concurrent carts");
        var product = createProduct(admin, category, "CONCURRENT-CART", "Cart race", "2.00", 10);
        var customer = userId(registerCustomer("first-add@example.com"));
        var outcomes = ConcurrentCalls.run(
                () -> cartService.addItem(customer, new AddCartItemRequest(product, 2)),
                () -> cartService.addItem(customer, new AddCartItemRequest(product, 3)));
        assertThat(outcomes).allSatisfy(outcome -> assertThat(outcome.error()).isNull());
        assertThat(jdbcTemplate.queryForObject("select count(*) from carts", Integer.class)).isEqualTo(1);
        assertThat(cartService.getCart(customer).totalItems()).isEqualTo(5);
        assertThat(jdbcTemplate.queryForObject("select count(*) from cart_items", Integer.class)).isEqualTo(1);
    }

    @Test
    void concurrentFirstDefaultAddressesBothSucceedWithExactlyOneDefault() throws Exception {
        var customer = userId(registerCustomer("first-address@example.com"));
        var request = new AddressRequest("Recipient", "1 Street", null, "Cairo", null, null, "Egypt", null, true);
        var outcomes = ConcurrentCalls.run(
                () -> addressService.create(customer, request), () -> addressService.create(customer, request));
        assertThat(outcomes).allSatisfy(outcome -> assertThat(outcome.error()).isNull());
        assertThat(jdbcTemplate.queryForObject("select count(*) from addresses", Integer.class)).isEqualTo(2);
        assertThat(jdbcTemplate.queryForObject(
                "select count(*) from addresses where is_default", Integer.class)).isEqualTo(1);

        var a = outcomes.getFirst().value().id();
        var b = outcomes.getLast().value().id();
        var changes = ConcurrentCalls.run(() -> addressService.setDefault(customer, a), () -> {
            addressService.delete(customer, b);
            return addressService.get(customer, a);
        });
        assertThat(changes).allSatisfy(outcome -> assertThat(outcome.error()).isNull());
        assertThat(addressService.list(customer)).singleElement()
                .satisfies(address -> assertThat(address.defaultAddress()).isTrue());
    }
}
