package tech.kayys.numou.survey.application.port.out;

/** Supplies collision-resistant response identifiers without coupling application code to infrastructure. */
public interface ResponseIdGenerator {
    String nextId();
}
