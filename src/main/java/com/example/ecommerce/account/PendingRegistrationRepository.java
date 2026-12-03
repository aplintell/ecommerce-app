package com.example.ecommerce.account;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

public interface PendingRegistrationRepository extends JpaRepository<PendingRegistration, Long> {

    /** Every attempt for the normalised email, oldest first. */
    List<PendingRegistration> findByEmailOrderByIdAsc(String email);
}
