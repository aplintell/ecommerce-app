package com.example.ecommerce.account;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class LengthLimitedPasswordEncoderTest {

    private static final String BCRYPT_PREFIX = "{bcrypt}$2a$";
    private static final String RAW_VALID = "Zq9#x123";
    private static final String RAW_WRONG = "Zq9#x124";
    private static final String RAW_72_ASCII = "a".repeat(72);
    private static final String RAW_EURO_24 = "€".repeat(24);

    private final LengthLimitedPasswordEncoder encoder = new LengthLimitedPasswordEncoder();

    @Test
    void encodeShouldReturnSaltedBcryptPrefixedHash() {
        String first = encoder.encode(RAW_VALID);
        String second = encoder.encode(RAW_VALID);

        assertThat(first).startsWith(BCRYPT_PREFIX).isNotEqualTo(second).isNotEqualTo(RAW_VALID);
        assertThat(second).startsWith(BCRYPT_PREFIX).isNotEqualTo(RAW_VALID);
    }

    @Test
    void matchesShouldBeTrueForTheRightRawValue() {
        String hash = encoder.encode(RAW_VALID);

        assertThat(encoder.matches(RAW_VALID, hash)).isTrue();
    }

    @Test
    void matchesShouldBeFalseForAWrongRawValue() {
        String hash = encoder.encode(RAW_VALID);

        assertThat(encoder.matches(RAW_WRONG, hash)).isFalse();
    }

    @Test
    void matchesShouldBeFalseForNullRaw() {
        String hash = encoder.encode(RAW_VALID);

        assertThat(encoder.matches(null, hash)).isFalse();
    }

    @Test
    void matchesShouldBeFalseForNullHash() {
        assertThat(encoder.matches(RAW_VALID, null)).isFalse();
    }

    @Test
    void matchesShouldAcceptExactly72Bytes() {
        String hash = encoder.encode(RAW_72_ASCII);

        assertThat(encoder.matches(RAW_72_ASCII, hash)).isTrue();
    }

    @Test
    void matchesShouldRejectMoreThan72BytesEvenWhenThePrefixMatches() {
        String hash = encoder.encode(RAW_72_ASCII);

        // Plain bcrypt compares only the first 72 bytes, so both would match without the guard.
        assertThat(encoder.matches("a".repeat(73), hash)).isFalse();
        assertThat(encoder.matches(RAW_72_ASCII + "b", hash)).isFalse();
    }

    @Test
    void matchesShouldRejectMultibyteValuesOver72Bytes() {
        String hash = encoder.encode(RAW_EURO_24);

        assertThat(encoder.matches("€".repeat(25), hash)).isFalse();
        assertThat(encoder.matches(RAW_EURO_24, hash)).isTrue();
    }

    @Test
    void upgradeEncodingShouldBeFalseForAFreshHash() {
        String hash = encoder.encode(RAW_VALID);

        assertThat(encoder.upgradeEncoding(hash)).isFalse();
    }
}
