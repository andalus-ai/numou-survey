package tech.kayys.numou.survey.domain.distribution;

/** Explicit capabilities granted to an anonymous respondent. Never implies tenant membership. */
public enum RespondentGrantScope {
    START_SESSION,
    READ_SESSION,
    WRITE_ANSWERS,
    SUBMIT_RESPONSE
}
