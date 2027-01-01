package com.ticketflow.customerservice.repos;

import com.ticketflow.customerservice.entities.Customer;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface CustomerRepo extends JpaRepository<Customer, Long> {

    boolean existsByEmail(String email);

    Optional<Customer> findBySubject(String subject);

    Optional<Customer> findByEmail(String email);
}
