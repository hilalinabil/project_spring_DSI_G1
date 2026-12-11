package com.ticketflow.customerservice.controllers;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** Keycloak user -> customer mapping (internal resolve) and the access rules of the public API. */
@SpringBootTest
@AutoConfigureMockMvc
class CustomerIdentityTest {

    @Autowired
    MockMvc mockMvc;

    private long resolve(String subject, String email) throws Exception {
        String json = mockMvc.perform(post("/internal/customers/resolve").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"subject":"%s","email":"%s","firstName":"Alice","lastName":"Martin"}
                                """.formatted(subject, email)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return ((Number) JsonPath.read(json, "$.id")).longValue();
    }

    private static MockHttpServletRequestBuilder as(MockHttpServletRequestBuilder request, String subject,
                                                    long customerId, String roles) {
        return request.header("X-User-Id", subject).header("X-Customer-Id", customerId).header("X-User-Roles", roles);
    }

    @Test
    void firstRequestCreatesTheCustomerAndLaterOnesFindIt() throws Exception {
        String subject = UUID.randomUUID().toString();
        long id = resolve(subject, subject + "@example.com");

        org.assertj.core.api.Assertions.assertThat(resolve(subject, subject + "@example.com")).isEqualTo(id);
        mockMvc.perform(as(get("/api/customers/me"), subject, id, "CUSTOMER"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.firstName").value("Alice"))
                .andExpect(jsonPath("$.email").value(subject + "@example.com"));
    }

    @Test
    void existingCustomerWithTheSameEmailIsLinkedNotDuplicated() throws Exception {
        String email = UUID.randomUUID() + "@example.com";
        String created = mockMvc.perform(as(post("/api/customers"), "admin", 1, "ADMIN")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"firstName\":\"Bob\",\"lastName\":\"Admin-made\",\"email\":\"" + email + "\"}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        long adminMadeId = ((Number) JsonPath.read(created, "$.id")).longValue();

        org.assertj.core.api.Assertions.assertThat(resolve(UUID.randomUUID().toString(), email.toUpperCase()))
                .isEqualTo(adminMadeId);
    }

    @Test
    void emailAlreadyLinkedToAnotherUserIsAConflict() throws Exception {
        String email = UUID.randomUUID() + "@example.com";
        resolve(UUID.randomUUID().toString(), email);

        mockMvc.perform(post("/internal/customers/resolve").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"subject\":\"other\",\"email\":\"" + email + "\"}"))
                .andExpect(status().isConflict());
    }

    @Test
    void customersOnlySeeAndEditThemselves() throws Exception {
        String alice = UUID.randomUUID().toString();
        long aliceId = resolve(alice, alice + "@example.com");
        String bob = UUID.randomUUID().toString();
        long bobId = resolve(bob, bob + "@example.com");

        mockMvc.perform(as(get("/api/customers/" + aliceId), alice, aliceId, "CUSTOMER")).andExpect(status().isOk());
        mockMvc.perform(as(get("/api/customers/" + bobId), alice, aliceId, "CUSTOMER"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("this resource belongs to another customer"));
        mockMvc.perform(as(put("/api/customers/me"), alice, aliceId, "CUSTOMER")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"firstName\":\"Alicia\",\"lastName\":\"Martin\",\"email\":\"" + alice
                                + "@example.com\",\"phone\":\"+212600000001\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.firstName").value("Alicia"));
        mockMvc.perform(as(get("/api/customers"), alice, aliceId, "CUSTOMER")).andExpect(status().isForbidden());
        mockMvc.perform(as(post("/api/customers"), alice, aliceId, "CUSTOMER")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"firstName\":\"X\",\"lastName\":\"Y\",\"email\":\"x@example.com\"}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void noIdentityIs401() throws Exception {
        mockMvc.perform(get("/api/customers/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));
        mockMvc.perform(get("/api/customers/1")).andExpect(status().isUnauthorized());
    }

    @Test
    void internalLookupNeedsNoIdentity() throws Exception {
        String subject = UUID.randomUUID().toString();
        long id = resolve(subject, subject + "@example.com");

        mockMvc.perform(get("/internal/customers/" + id)).andExpect(status().isOk());
        mockMvc.perform(get("/internal/customers/999999")).andExpect(status().isNotFound());
    }
}
