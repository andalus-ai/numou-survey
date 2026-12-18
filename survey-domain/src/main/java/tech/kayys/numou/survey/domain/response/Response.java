package tech.kayys.numou.survey.domain.response;

import tech.kayys.numou.foundation.domain.tenant.TenantId;
import tech.kayys.numou.survey.domain.DomainException;
import tech.kayys.numou.survey.domain.ErrorCode;
import tech.kayys.numou.survey.domain.answer.AnswerValue;
import tech.kayys.numou.survey.domain.event.DomainEvent;
import tech.kayys.numou.survey.domain.id.QuestionId;
import tech.kayys.numou.survey.domain.id.ResponseId;
import tech.kayys.numou.survey.domain.id.SurveyId;
import tech.kayys.numou.survey.domain.quiz.ScoreResult;

import java.time.Instant;
import java.util.*;

/** One respondent's attempt at one exact survey publication. */
public final class Response {
    private final ResponseId id;
    private final TenantId tenantId;
    private final SurveyId surveyId;
    private final String respondentId;
    private final int attempt;
    private final Instant startedAt;
    /** Zero only for legacy flows not yet migrated to publication snapshots. */
    private final int publishedVersion;
    /** Null only for legacy responses created without an immutable publication snapshot. */
    private final String schemaFingerprint;
    private ResponseStatus status = ResponseStatus.IN_PROGRESS;
    private final Map<QuestionId, AnswerValue> answers = new LinkedHashMap<>();
    private Instant submittedAt;
    private ScoreResult score;
    private long persistedVersion;
    private final List<DomainEvent> events = new ArrayList<>();

    private Response(ResponseId id, TenantId tenantId, SurveyId surveyId, String respondentId,
                     int attempt, Instant startedAt, int publishedVersion, String schemaFingerprint) {
        this.id = Objects.requireNonNull(id, "id");
        this.tenantId = Objects.requireNonNull(tenantId, "tenantId");
        this.surveyId = Objects.requireNonNull(surveyId, "surveyId");
        if (attempt < 1) throw new IllegalArgumentException("attempt must be positive");
        this.attempt = attempt;
        this.respondentId = respondentId;
        this.startedAt = Objects.requireNonNull(startedAt, "startedAt");
        if (publishedVersion < 0) throw new IllegalArgumentException("publishedVersion cannot be negative");
        if (publishedVersion == 0 && schemaFingerprint != null)
            throw new IllegalArgumentException("legacy response cannot have a schema fingerprint");
        if (publishedVersion > 0 && (schemaFingerprint == null || schemaFingerprint.isBlank()))
            throw new IllegalArgumentException("published response requires a schema fingerprint");
        this.publishedVersion = publishedVersion;
        this.schemaFingerprint = schemaFingerprint;
    }

    private Response(Response o) {
        this(o.id, o.tenantId, o.surveyId, o.respondentId, o.attempt, o.startedAt,
                o.publishedVersion, o.schemaFingerprint);
        this.status = o.status;
        this.answers.putAll(o.answers);
        this.submittedAt = o.submittedAt;
        this.score = o.score;
        this.persistedVersion = o.persistedVersion;
    }

    /** Legacy factory retained for existing tenant-authoring flows during migration. */
    public static Response start(ResponseId id, TenantId tenantId, SurveyId surveyId,
                                 String respondentId, int attempt, Instant now) {
        return new Response(id, tenantId, surveyId, respondentId, attempt, now, 0, null);
    }

    /** Respondent sessions must use this factory to pin the immutable publication snapshot. */
    public static Response startForPublication(ResponseId id, TenantId tenantId, SurveyId surveyId,
                                               int publishedVersion, String schemaFingerprint,
                                               String respondentId, int attempt, Instant now) {
        return new Response(id, tenantId, surveyId, respondentId, attempt, now,
                publishedVersion, schemaFingerprint);
    }

    /** Rehydrates the respondent-session state needed by the session-start boundary. */
    public static Response restoreSession(ResponseId id, TenantId tenantId, SurveyId surveyId,
                                          String respondentId, int attempt, Instant startedAt,
                                          int publishedVersion, String schemaFingerprint,
                                          ResponseStatus status, Instant submittedAt,
                                          long persistedVersion) {
        Response response = startForPublication(id, tenantId, surveyId, publishedVersion,
                schemaFingerprint, respondentId, attempt, startedAt);
        if (status == ResponseStatus.SUBMITTED) {
            if (submittedAt == null) throw new IllegalArgumentException("submittedAt is required for submitted response");
            response.submit(null, submittedAt);
            response.pullEvents();
        } else if (status != ResponseStatus.IN_PROGRESS || submittedAt != null) {
            throw new IllegalArgumentException("inconsistent response lifecycle state");
        }
        if (persistedVersion < 0) throw new IllegalArgumentException("persistedVersion cannot be negative");
        response.acknowledgePersisted(persistedVersion);
        return response;
    }

    public Response copy() { return new Response(this); }

    public void record(QuestionId q, AnswerValue a) {
        assertOpen();
        answers.put(Objects.requireNonNull(q, "question"), Objects.requireNonNull(a, "answer"));
    }

    public void clear(QuestionId q) { assertOpen(); answers.remove(q); }
    public void retainOnly(Set<QuestionId> visible) { assertOpen(); answers.keySet().retainAll(visible); }

    /** @param scoreOrNull grading outcome for quizzes, null for plain surveys */
    public void submit(ScoreResult scoreOrNull, Instant now) {
        assertOpen();
        this.status = ResponseStatus.SUBMITTED;
        this.submittedAt = Objects.requireNonNull(now, "now");
        this.score = scoreOrNull;
        events.add(new DomainEvent.ResponseSubmitted(tenantId, surveyId, id,
                scoreOrNull == null ? null : scoreOrNull.percent(), now));
    }

    private void assertOpen() {
        if (status != ResponseStatus.IN_PROGRESS)
            throw new DomainException(ErrorCode.INVALID_STATE, "Response already submitted");
    }

    public ResponseId id() { return id; }
    public TenantId tenantId() { return tenantId; }
    public SurveyId surveyId() { return surveyId; }
    public Optional<String> respondentId() { return Optional.ofNullable(respondentId); }
    public int attempt() { return attempt; }
    public Instant startedAt() { return startedAt; }
    public int publishedVersion() { return publishedVersion; }
    public Optional<String> schemaFingerprint() { return Optional.ofNullable(schemaFingerprint); }
    public boolean isPublicationBound() { return publishedVersion > 0 && schemaFingerprint != null; }
    public ResponseStatus status() { return status; }
    public Map<QuestionId, AnswerValue> answers() { return Collections.unmodifiableMap(answers); }
    public Optional<Instant> submittedAt() { return Optional.ofNullable(submittedAt); }
    public Optional<ScoreResult> score() { return Optional.ofNullable(score); }
    public long persistedVersion() { return persistedVersion; }
    public void acknowledgePersisted(long v) { this.persistedVersion = v; }

    public List<DomainEvent> pullEvents() {
        List<DomainEvent> out = List.copyOf(events);
        events.clear();
        return out;
    }
}
