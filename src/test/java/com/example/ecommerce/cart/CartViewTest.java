package com.example.ecommerce.cart;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

class CartViewTest {

    private final CartLine line =
            new CartLine(1L, "Mug", new BigDecimal("5.00"), 2, new BigDecimal("10.00"), 10, false);

    private CartView viewOf(List<CartLine> lines, List<String> notices) {
        return new CartView(lines, new BigDecimal("10.00"), new BigDecimal("10.00"), 2, notices, true);
    }

    @Test
    void viewShouldNotChangeWhenSourceListsChange() {
        List<CartLine> sourceLines = new ArrayList<>(List.of(line));
        List<String> sourceNotices = new ArrayList<>(List.of("n"));
        CartView view = viewOf(sourceLines, sourceNotices);

        sourceLines.clear();
        sourceNotices.clear();

        assertThat(view.lines()).hasSize(1);
        assertThat(view.notices()).contains("n");
    }

    @Test
    void listsShouldBeUnmodifiable() {
        CartView view = viewOf(new ArrayList<>(List.of(line)), new ArrayList<>(List.of("n")));

        assertThatThrownBy(() -> view.lines().add(line)).isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> view.notices().add("x")).isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void emptyViewShouldBeEmpty() {
        CartView view = new CartView(List.of(), BigDecimal.ZERO, BigDecimal.ZERO, 0, List.of(), false);

        assertThat(view.isEmpty()).isTrue();
        assertThat(view.lines()).isEmpty();
        assertThat(view.notices()).isEmpty();
    }

    @Test
    void immutableInputsShouldKeepTheirContent() {
        CartLine other = new CartLine(2L, "Pen", new BigDecimal("1.50"), 1, new BigDecimal("1.50"), 5, false);
        CartView view = viewOf(List.of(line, other), List.of("first", "second"));

        assertThat(view.isEmpty()).isFalse();
        assertThat(view.lines()).containsExactly(line, other);
        assertThat(view.notices()).containsExactly("first", "second");
    }
}
