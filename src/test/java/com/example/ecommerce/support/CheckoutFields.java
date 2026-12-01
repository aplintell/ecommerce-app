package com.example.ecommerce.support;

import java.util.List;

/**
 * Field names of the checkout form ({@code templates/checkout/form.html}).
 */
public final class CheckoutFields {

    /** Fields bound with {@code th:field} (the card number and CVV are never bound, so they are never re-rendered). */
    public static final List<String> BOUND = List.of(
            "fullName", "email", "addressLine1", "addressLine2", "city",
            "postalCode", "country", "cardholderName", "expiryMonth", "expiryYear");

    /** Every field posted by the checkout form. */
    public static final List<String> ALL = List.of(
            "fullName", "email", "addressLine1", "addressLine2", "city",
            "postalCode", "country", "cardholderName", "expiryMonth", "expiryYear",
            "cardNumber", "cvv");

    private CheckoutFields() {
    }
}
