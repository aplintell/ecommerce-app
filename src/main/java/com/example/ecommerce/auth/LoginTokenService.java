package com.example.ecommerce.auth;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Optional;
import java.util.regex.Pattern;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Issues and checks one-time login tokens. The raw token leaves this class only through
 * {@link #issue(AppUser)}; the database holds its SHA-256 hash.
 */
@Service
public class LoginTokenService {

    private static final int TOKEN_BYTES = 32;

    /** 32 bytes as URL-safe base64 without padding. */
    private static final Pattern TOKEN_FORMAT = Pattern.compile("[A-Za-z0-9_-]{43}");

    private final LoginTokenRepository tokenRepository;
    private final AppUserRepository userRepository;
    private final Clock clock;
    private final Duration tokenTtl;
    private final SecureRandom random = new SecureRandom();

    public LoginTokenService(LoginTokenRepository tokenRepository, AppUserRepository userRepository, Clock clock,
                             @Value("${app.auth.token-ttl}") Duration tokenTtl) {
        this.tokenRepository = tokenRepository;
        this.userRepository = userRepository;
        this.clock = clock;
        this.tokenTtl = tokenTtl;
    }

    /**
     * Creates a new token for the user and invalidates the user's earlier unused tokens.
     */
    @Transactional
    public IssuedToken issue(AppUser user) {
        // Without the lock, two parallel requests could both leave a live token behind.
        userRepository.findByIdForUpdate(user.getId()).orElseThrow();
        Instant now = now();
        tokenRepository.invalidateUnusedForUser(user.getId(), now);

        byte[] bytes = new byte[TOKEN_BYTES];
        random.nextBytes(bytes);
        String raw = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        Instant expiresAt = now.plus(tokenTtl);
        tokenRepository.save(new LoginToken(user.getId(), hash(raw), now, expiresAt));
        return new IssuedToken(raw, expiresAt);
    }

    /** True if the token could be consumed right now. Does not use it up. */
    @Transactional(readOnly = true)
    public boolean validate(String raw) {
        Instant now = now();
        return find(raw).filter(token -> token.isUsableAt(now)).isPresent();
    }

    /**
     * Uses up the token and returns its user. Empty if the token is unknown, malformed, expired
     * or already used, or if the user has been disabled since the token was issued.
     */
    @Transactional
    public Optional<AppUser> consume(String raw) {
        return find(raw)
                .filter(token -> tokenRepository.consume(token.getId(), now()) == 1)
                .flatMap(token -> userRepository.findById(token.getUserId()))
                .filter(AppUser::isEnabled);
    }

    private Optional<LoginToken> find(String raw) {
        if (raw == null || !TOKEN_FORMAT.matcher(raw).matches()) {
            return Optional.empty();
        }
        return tokenRepository.findByTokenHash(hash(raw));
    }

    /** Truncated to the precision of the DATETIME(6) columns. */
    private Instant now() {
        return clock.instant().truncatedTo(ChronoUnit.MICROS);
    }

    private static String hash(String raw) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(raw.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is not available", e);
        }
    }

    /** A freshly issued token. {@code toString()} hides the raw value. */
    public record IssuedToken(String raw, Instant expiresAt) {

        @Override
        public String toString() {
            return "IssuedToken[raw=***, expiresAt=" + expiresAt + "]";
        }
    }
}
