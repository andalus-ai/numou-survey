package tech.kayys.numou.survey.application.port.out;

import java.time.Instant;
import java.util.Optional;

/**
 * Adapter boundary to the Numou Security capability-credential primitive.
 * Implementations issue high-entropy secrets, deliver the secret once, and retain only a
 * versioned keyed digest for lookup. The Survey application never hashes bearer secrets itself.
 */
public interface CredentialMaterialPort {
    IssuedCredential issue(CredentialPurpose purpose, String resourceReference, Instant expiresAt);

    /** Resolve a presented secret to its opaque, non-secret credential reference. */
    Optional<String> resolve(String presentedSecret, CredentialPurpose expectedPurpose);

    void revoke(String credentialReference, CredentialPurpose purpose);

    enum CredentialPurpose {
        SURVEY_DISTRIBUTION_LINK,
        SURVEY_RESPONDENT_GRANT
    }

    record IssuedCredential(String reference, String oneTimeSecret) {
        public IssuedCredential {
            if (reference == null || reference.isBlank()) throw new IllegalArgumentException("reference is required");
            if (oneTimeSecret == null || oneTimeSecret.isBlank()) throw new IllegalArgumentException("oneTimeSecret is required");
        }
    }
}
