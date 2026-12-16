package tech.kayys.numou.survey.domain.id;

import tech.kayys.numou.foundation.domain.identifier.DomainId;
import tech.kayys.numou.survey.domain.Guard;

public record DistributionLinkId(String value) implements DomainId<String> {
    public DistributionLinkId {
        value = Guard.notBlank(value, "distributionLinkId");
    }

    public static DistributionLinkId of(String value) {
        return new DistributionLinkId(value);
    }

    @Override
    public String toString() { return value; }
}
