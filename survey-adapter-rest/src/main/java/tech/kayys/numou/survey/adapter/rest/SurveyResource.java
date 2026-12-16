package tech.kayys.numou.survey.adapter.rest;

import jakarta.inject.Inject;
import jakarta.ws.rs.*;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import tech.kayys.numou.survey.application.TenantContext;
import tech.kayys.numou.survey.application.port.in.SurveyAuthoringUseCase;
import tech.kayys.numou.survey.application.port.in.SurveyLifecycleUseCase;
import tech.kayys.numou.survey.domain.id.SurveyId;
import tech.kayys.numou.survey.domain.survey.Survey;
import tech.kayys.numou.survey.domain.survey.SurveyKind;
import tech.kayys.numou.survey.domain.survey.SurveyStatus;

import java.util.List;

@Path("/api/v1/surveys")
@Produces(MediaType.APPLICATION_JSON)
@Consumes(MediaType.APPLICATION_JSON)
public class SurveyResource {
    private final SurveyAuthoringUseCase authoring;
    private final SurveyLifecycleUseCase lifecycle;
    private final TenantContext tenant;

    @Inject
    public SurveyResource(SurveyAuthoringUseCase authoring, SurveyLifecycleUseCase lifecycle, TenantContext tenant) {
        this.authoring = authoring;
        this.lifecycle = lifecycle;
        this.tenant = tenant;
    }

    @POST
    public Response create(CreateSurveyRequest request) {
        if (request == null) throw new BadRequestException("Request body is required");
        SurveyKind kind = request.kind() == null ? SurveyKind.SURVEY : parseKind(request.kind());
        Survey survey = authoring.createSurvey(tenant,
                new SurveyAuthoringUseCase.CreateSurvey(request.title(), request.description(), kind));
        return Response.status(Response.Status.CREATED).entity(SurveyResponse.from(survey)).build();
    }

    @GET
    public List<SurveyResponse> list(@QueryParam("status") String status) {
        SurveyStatus filter = status == null || status.isBlank() ? null : parseStatus(status);
        return authoring.listSurveys(tenant, filter).stream().map(SurveyResponse::from).toList();
    }

    @GET
    @Path("/{surveyId}")
    public SurveyResponse get(@PathParam("surveyId") String surveyId) {
        return SurveyResponse.from(authoring.getSurvey(tenant, new SurveyId(surveyId)));
    }

    @GET
    @Path("/{surveyId}/readiness")
    public ReadinessResponse readiness(@PathParam("surveyId") String surveyId) {
        List<String> problems = lifecycle.checkReadiness(tenant, new SurveyId(surveyId));
        return new ReadinessResponse(problems.isEmpty(), problems);
    }

    @POST
    @Path("/{surveyId}/publish")
    public SurveyResponse publish(@PathParam("surveyId") String surveyId) {
        return SurveyResponse.from(lifecycle.publish(tenant, new SurveyId(surveyId)));
    }

    @POST
    @Path("/{surveyId}/close")
    public SurveyResponse close(@PathParam("surveyId") String surveyId) {
        return SurveyResponse.from(lifecycle.close(tenant, new SurveyId(surveyId)));
    }

    @POST
    @Path("/{surveyId}/archive")
    public SurveyResponse archive(@PathParam("surveyId") String surveyId) {
        return SurveyResponse.from(lifecycle.archive(tenant, new SurveyId(surveyId)));
    }

    @POST
    @Path("/{surveyId}/revise")
    public Response revise(@PathParam("surveyId") String surveyId) {
        Survey revised = lifecycle.revise(tenant, new SurveyId(surveyId));
        return Response.status(Response.Status.CREATED).entity(SurveyResponse.from(revised)).build();
    }

    private static SurveyKind parseKind(String value) {
        try { return SurveyKind.valueOf(value.trim().toUpperCase()); }
        catch (RuntimeException invalid) { throw new BadRequestException("kind must be SURVEY or QUIZ"); }
    }

    private static SurveyStatus parseStatus(String value) {
        try { return SurveyStatus.valueOf(value.trim().toUpperCase()); }
        catch (RuntimeException invalid) { throw new BadRequestException("Unsupported survey status"); }
    }

    public record CreateSurveyRequest(String title, String description, String kind) {}
    public record ReadinessResponse(boolean ready, List<String> problems) {}
    public record SurveyResponse(String id, String title, String description, String kind, String status,
                                 int version, int questionCount, String createdAt, String updatedAt) {
        static SurveyResponse from(Survey survey) {
            return new SurveyResponse(survey.id().value(), survey.title(), survey.description(), survey.kind().name(),
                    survey.status().name(), survey.version(), survey.questionCount(),
                    survey.createdAt().toString(), survey.updatedAt().toString());
        }
    }
}
