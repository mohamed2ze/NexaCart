package com.nexacart.user;

import com.nexacart.common.exception.ApiException;
import com.nexacart.support.ConcurrentCalls;
import com.nexacart.support.IntegrationTestBase;
import com.nexacart.user.dto.AdminUpdateUserRequest;
import com.nexacart.user.entity.Role;
import com.nexacart.user.service.UserService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class UserConcurrencyIntegrationTest extends IntegrationTestBase {

    @Autowired
    private UserService userService;

    @Test
    void concurrentCrossDemotionsLeaveOneEnabledAdmin() throws Exception {
        var a = userId(createAdmin("admin-a@example.com"));
        var b = userId(createAdmin("admin-b@example.com"));
        var demote = new AdminUpdateUserRequest(Role.CUSTOMER, true);
        var outcomes = ConcurrentCalls.run(
                () -> userService.adminUpdateUser(a, b, demote),
                () -> userService.adminUpdateUser(b, a, demote));

        assertThat(outcomes.stream().filter(result -> result.error() == null)).hasSize(1);
        var failure = outcomes.stream().map(ConcurrentCalls.Outcome::error)
                .filter(error -> error != null).findFirst().orElseThrow();
        assertThat(failure).isInstanceOf(ApiException.class);
        assertThat(((ApiException) failure).getCode()).isEqualTo("LAST_ADMIN");
        assertThat(userRepository.countByRoleAndEnabledTrue(Role.ADMIN)).isEqualTo(1);
    }

    @Test
    void concurrentCrossDisablesLeaveOneEnabledAdmin() throws Exception {
        var a = userId(createAdmin("disable-a@example.com"));
        var b = userId(createAdmin("disable-b@example.com"));
        var disable = new AdminUpdateUserRequest(Role.ADMIN, false);
        var outcomes = ConcurrentCalls.run(
                () -> userService.adminUpdateUser(a, b, disable),
                () -> userService.adminUpdateUser(b, a, disable));
        assertThat(outcomes.stream().filter(result -> result.error() == null)).hasSize(1);
        assertThat(outcomes.stream().map(ConcurrentCalls.Outcome::error).filter(error -> error != null))
                .singleElement().isInstanceOfSatisfying(ApiException.class,
                        error -> assertThat(error.getCode()).isEqualTo("LAST_ADMIN"));
        assertThat(userRepository.countByRoleAndEnabledTrue(Role.ADMIN)).isEqualTo(1);
    }

    @Test
    void selfDemotionAndDisableRemainRejectedAndPromotionWorks() throws Exception {
        var admin = userId(createAdmin("self-admin@example.com"));
        var customer = userId(registerCustomer("promote@example.com"));
        assertThatThrownBy(() -> userService.adminUpdateUser(admin, admin,
                new AdminUpdateUserRequest(Role.CUSTOMER, true)))
                .isInstanceOfSatisfying(ApiException.class,
                        error -> assertThat(error.getCode()).isEqualTo("SELF_ADMIN_CHANGE_NOT_ALLOWED"));
        assertThatThrownBy(() -> userService.adminUpdateUser(admin, admin,
                new AdminUpdateUserRequest(Role.ADMIN, false)))
                .isInstanceOfSatisfying(ApiException.class,
                        error -> assertThat(error.getCode()).isEqualTo("SELF_ADMIN_CHANGE_NOT_ALLOWED"));
        assertThat(userService.adminUpdateUser(admin, customer,
                new AdminUpdateUserRequest(Role.ADMIN, true)).role()).isEqualTo(Role.ADMIN);
    }
}
