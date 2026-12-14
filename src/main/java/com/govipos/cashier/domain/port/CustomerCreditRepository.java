package com.govipos.cashier.domain.port;

import com.govipos.cashier.domain.model.Customer;
import java.util.List;
import java.util.Optional;

/**
 * Domain repository port for customer credit profile persistence and lookup.
 */
public interface CustomerCreditRepository {

    Optional<Customer> findById(String customerId);

    Optional<Customer> findByIdIncludingDeleted(String customerId);

    List<Customer> searchActiveCustomers(String query);

    void saveCustomer(Customer customer);

    boolean softDeleteCustomer(String customerId);
}
