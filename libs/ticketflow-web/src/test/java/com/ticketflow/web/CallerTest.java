package com.ticketflow.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class CallerTest {

    @Test
    void headersBecomeACaller() {
        Caller caller = CallerArgumentResolver.resolve("sub-1", "7", "CUSTOMER, STAFF");

        assertThat(caller.isAuthenticated()).isTrue();
        assertThat(caller.customerId()).isEqualTo(7L);
        assertThat(caller.roles()).containsExactlyInAnyOrder("CUSTOMER", "STAFF");
        assertThat(caller.isAdmin()).isFalse();
    }

    @Test
    void missingOrMalformedHeadersAreAnonymous() {
        assertThat(CallerArgumentResolver.resolve(null, "7", "ADMIN").isAuthenticated()).isFalse();
        assertThat(CallerArgumentResolver.resolve("sub", "x7", "ADMIN").isAuthenticated()).isFalse();
        assertThat(CallerArgumentResolver.resolve("sub", null, null).roles()).isEmpty();
    }

    @Test
    void ownershipRules() {
        Caller alice = Caller.of("a", 1L, Caller.CUSTOMER);
        Caller admin = Caller.of("x", 9L, Caller.ADMIN);

        alice.requireOwnerOrAdmin(1L);
        admin.requireOwnerOrAdmin(1L);
        assertThatThrownBy(() -> alice.requireOwnerOrAdmin(2L)).isInstanceOf(ForbiddenException.class);
        assertThatThrownBy(() -> Caller.anonymous().requireOwnerOrAdmin(1L))
                .isInstanceOf(AuthenticationRequiredException.class);
    }

    @Test
    void listingScope() {
        Caller alice = Caller.of("a", 1L, Caller.CUSTOMER);
        Caller admin = Caller.of("x", 9L, Caller.ADMIN);

        assertThat(alice.customerScope(null)).isEqualTo(1L);
        assertThat(alice.customerScope(1L)).isEqualTo(1L);
        assertThatThrownBy(() -> alice.customerScope(2L)).isInstanceOf(ForbiddenException.class);
        assertThat(admin.customerScope(2L)).isEqualTo(2L);
        assertThatThrownBy(() -> admin.customerScope(null)).isInstanceOf(BadRequestException.class);
    }

    @Test
    void roleChecks() {
        Caller staff = Caller.of("s", null, Caller.STAFF);

        staff.requireAnyRole(Caller.STAFF, Caller.ADMIN);
        assertThatThrownBy(() -> staff.requireAnyRole(Caller.ADMIN)).isInstanceOf(ForbiddenException.class);
        assertThatThrownBy(staff::requireCustomerId).isInstanceOf(ForbiddenException.class);
    }
}
