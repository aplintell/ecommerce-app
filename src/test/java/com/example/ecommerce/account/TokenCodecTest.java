package com.example.ecommerce.account;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.security.SecureRandom;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

class TokenCodecTest {

    private final SecureRandom random = new SecureRandom();

    @Test
    void generateShouldGive43UrlSafeCharacters() {
        String token = TokenCodec.generate(random);

        assertThat(token).hasSize(43).matches("[A-Za-z0-9_-]{43}");
    }

    @Test
    void generateShouldGiveDifferentTokens() {
        String first = TokenCodec.generate(random);
        String second = TokenCodec.generate(random);

        assertThat(first).isNotEqualTo(second);
    }

    @ParameterizedTest
    @MethodSource("wellFormedCases")
    void isWellFormedShouldAcceptOnlyThe43CharacterAlphabet(String candidate, boolean expected) {
        assertThat(TokenCodec.isWellFormed(candidate)).isEqualTo(expected);
    }

    static Stream<Arguments> wellFormedCases() {
        return Stream.of(
                Arguments.of("A".repeat(42) + "_", true),
                Arguments.of(nullToken(), false),
                Arguments.of("", false),
                Arguments.of("A".repeat(42), false),
                Arguments.of("A".repeat(44), false),
                Arguments.of("+".repeat(43), false));
    }

    private static String nullToken() {
        return null;
    }

    @Test
    void sha256HexShouldMatchTheKnownVector() {
        assertThat(TokenCodec.sha256Hex("abc"))
                .isEqualTo("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad");
    }

    @Test
    void newDigestShouldRejectAnUnknownAlgorithm() {
        assertThatThrownBy(() -> TokenCodec.newDigest("NO-SUCH-DIGEST"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("NO-SUCH-DIGEST is not available");
    }
}
