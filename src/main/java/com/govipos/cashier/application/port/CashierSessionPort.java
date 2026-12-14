package com.govipos.cashier.application.port;

import com.govipos.cashier.domain.model.Customer;
import com.govipos.cashier.domain.model.SaleTransaction.TransactionMode;

/**
 * Application port abstracting cashier UI session state from presentation frameworks.
 */
public interface CashierSessionPort {

    TransactionMode getTransactionMode();

    void setTransactionMode(TransactionMode mode);

    Customer getSelectedCustomer();

    void setSelectedCustomer(Customer customer);
}
