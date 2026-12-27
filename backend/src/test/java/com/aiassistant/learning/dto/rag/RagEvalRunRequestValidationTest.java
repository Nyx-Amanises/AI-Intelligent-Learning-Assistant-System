package com.aiassistant.learning.dto.rag;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class RagEvalRunRequestValidationTest {
    private static final ValidatorFactory FACTORY = Validation.buildDefaultValidatorFactory();
    private static final Validator VALIDATOR = FACTORY.getValidator();

    @AfterAll
    static void closeValidator() {
        FACTORY.close();
    }

    @ParameterizedTest
    @ValueSource(strings = {"TEXT", "VECTOR_ONLY", "VECTOR_RERANK", "HYBRID_RRF"})
    void acceptsEveryStrategyOfferedByTheRunDialog(String strategy) {
        RagEvalRunRequest request = new RagEvalRunRequest();
        request.setStrategy(strategy);
        assertTrue(VALIDATOR.validate(request).isEmpty());
    }

    @Test
    void rejectsUnknownStrategy() {
        RagEvalRunRequest request = new RagEvalRunRequest();
        request.setStrategy("HYBRID");
        var violations = VALIDATOR.validate(request);
        assertEquals(1, violations.size());
        assertEquals("strategy", violations.iterator().next().getPropertyPath().toString());
    }
}
