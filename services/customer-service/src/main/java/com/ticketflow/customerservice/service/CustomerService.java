package com.ticketflow.customerservice.service;

import com.ticketflow.customerservice.dto.CustomerRequest;
import com.ticketflow.customerservice.dto.ResolveRequest;
import com.ticketflow.customerservice.entities.Customer;
import com.ticketflow.customerservice.exceptions.CustomerNotFoundException;
import com.ticketflow.customerservice.exceptions.DuplicateEmailException;
import com.ticketflow.customerservice.repos.CustomerRepo;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional
public class CustomerService {

    private final CustomerRepo repo;

    public CustomerService(CustomerRepo repo) {
        this.repo = repo;
    }

    public Customer create(CustomerRequest request) {
        String email = normalize(request.email());
        if (repo.existsByEmail(email)) {
            throw new DuplicateEmailException(email);
        }
        return repo.save(new Customer(
                request.firstName(), request.lastName(), email, request.phone()));
    }

    @Transactional(readOnly = true)
    public Customer get(Long id) {
        return repo.findById(id).orElseThrow(() -> new CustomerNotFoundException(id));
    }

    /** One page of customers, ordered by id. */
    @Transactional(readOnly = true)
    public Page<Customer> list(int page, int size) {
        return repo.findAll(PageRequest.of(page, size, Sort.by("id")));
    }

    public Customer update(Long id, CustomerRequest request) {
        Customer customer = get(id);
        String email = normalize(request.email());
        if (!customer.getEmail().equals(email) && repo.existsByEmail(email)) {
            throw new DuplicateEmailException(email);
        }
        customer.update(request.firstName(), request.lastName(), email, request.phone());
        // Flush now: a unique-constraint violation (concurrent update to the same
        // email) surfaces here as a DataIntegrityViolationException (409), not
        // later at commit time.
        repo.flush();
        return customer;
    }

    /**
     * The customer of a Keycloak user, created on their first request (self
     * registration through Keycloak). An existing customer with the same email
     * and no user yet (created by an admin) is linked instead. A customer whose
     * email is already linked to ANOTHER user is a conflict (409).
     */
    public Customer resolve(ResolveRequest request) {
        return repo.findBySubject(request.subject()).orElseGet(() -> {
            String email = normalize(request.email());
            Customer customer = repo.findByEmail(email).orElse(null);
            if (customer != null) {
                if (customer.getSubject() != null) {
                    throw new DuplicateEmailException(email);
                }
                customer.linkTo(request.subject());
                return customer;
            }
            customer = new Customer(orDefault(request.firstName(), "-"), orDefault(request.lastName(), "-"),
                    email, null);
            customer.linkTo(request.subject());
            // Flush now: two first requests of the same new user race on the
            // unique subject/email; the loser gets a 409 and the gateway retries.
            return repo.saveAndFlush(customer);
        });
    }

    public void delete(Long id) {
        repo.delete(get(id));
    }

    private static String orDefault(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value.trim();
    }

    private String normalize(String email) {
        return email.trim().toLowerCase();
    }
}
