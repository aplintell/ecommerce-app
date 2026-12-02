package com.example.ecommerce.account;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class LengthLimitedPasswordEncoderTest {

    private static final String RAW_VALID = "Zq9#x123";
    private static final String RAW_OTHER = "Zq9#x124";

    private final LengthLimitedPasswordEncoder encoder = new LengthLimitedPasswordEncoder();

    @Test
    void encodeShouldProduceAPrefixedBcryptHash() {
        // Given a valid raw value, when encoded
        String hash = encoder.encode(RAW_VALID);

        // Then the hash carries the {bcrypt} prefix and matches the raw value
        assertThat(hash).startsWith("{bcrypt}$2").doesNotContain(RAW_VALID);
        assertThat(encoder.matches(RAW_VALID, hash)).isTrue();
    }

    @Test
    void matchesShouldAcceptOnlyTheRightPassword() {
        // Given a hash of the valid raw value
        String hash = encoder.encode(RAW_VALID);

        // When a different value is checked, then it does not match
        assertThat(encoder.matches(RAW_OTHER, hash)).isFalse();
        assertThat(encoder.matches(RAW_VALID, hash)).isTrue();
    }

    @Test
    void matchesShouldRejectAPasswordOver72BytesSharingTheFirst72() {
        // Given a hash of a 72 byte value
        String hash72 = encoder.encode("a".repeat(72));

        // When a 73 byte value sharing the first 72 bytes is checked, then it does not match
        assertThat(encoder.matches("a".repeat(72) + "b", hash72)).isFalse();
        assertThat(encoder.matches("a".repeat(72), hash72)).isTrue();
    }

    @Test
    void matchesShouldRejectNulls() {
        // Given a hash
        String hash = encoder.encode(RAW_VALID);

        // When either argument is null, then nothing matches
        assertThat(encoder.matches(null, hash)).isFalse();
        assertThat(encoder.matches(RAW_VALID, null)).isFalse();
    }

    @Test
    void upgradeEncodingShouldBeFalseForAFreshHash() {
        // Given a fresh hash, when asked whether to upgrade, then no
        String hash = encoder.encode(RAW_VALID);

        assertThat(hash).isNotNull();
        assertThat(encoder.upgradeEncoding(hash)).isFalse();
    }
}
