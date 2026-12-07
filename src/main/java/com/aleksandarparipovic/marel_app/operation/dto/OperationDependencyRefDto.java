package com.aleksandarparipovic.marel_app.operation.dto;

/** Druga strana jedne zavisnosti (V89): okidač ili uslovna, imenom i id-jem. */
public record OperationDependencyRefDto(Long operationId, String operationName) {
}
