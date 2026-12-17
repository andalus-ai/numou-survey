package tech.kayys.numou.survey.application.port.out;

import java.util.List;

/**
 * Delegates idempotency-key protection to the shared Numou Security capability.
 * Implementations return the current digest first, followed by retained previous-key-version
 * digests during rotation. The adapter persists only the first (current) digest for a new
 * reservation and checks all returned versions for a replay. Each digest is exactly 32 bytes and carries its opaque key version.
 */
public interface IdempotencyKeyDigestPort {
    List<KeyedDigest> digestsForLookup(String purpose, String rawKey);

    record KeyedDigest(String keyVersion, byte[] digest) {
        public KeyedDigest {
            if (keyVersion == null || keyVersion.isBlank())
                throw new IllegalArgumentException("keyVersion is required");
            if (digest == null || digest.length != 32)
                throw new IllegalArgumentException("digest must be 32 bytes");
            digest = digest.clone();
        }

        @Override
        public byte[] digest() {
            return digest.clone();
        }
    }
}
