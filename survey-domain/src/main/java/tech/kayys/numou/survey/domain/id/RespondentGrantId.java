package tech.kayys.numou.survey.domain.id;

import tech.kayys.numou.foundation.domain.identifier.DomainId;
import tech.kayys.numou.survey.domain.Guard;

public record RespondentGrantId(String value) implements DomainId<String> {
    public RespondentGrantId {
        value = Guard.notBlank(value, "respondentGrantId");
    }

    public static RespondentGrantId of(String value) {
        return new RespondentGrantId(value);
    }

    @Override
    public String toString() { return value; }
}
