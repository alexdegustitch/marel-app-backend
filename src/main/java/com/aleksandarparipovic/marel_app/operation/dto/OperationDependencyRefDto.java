package com.aleksandarparipovic.marel_app.operation.dto;

/**
 * Druga strana jedne zavisnosti (V89): okidač ili uslovna, imenom i id-jem.
 *
 * <p>V100 — uslov uz celu GRUPU stiže kao po jedan red za svaku njenu živu
 * mašinu, sa istim {@code groupId}: ko gleda samo operacije radi kao i do sada, a
 * ko ispisuje uslov zna da je to grupa i piše njen naziv jednom.
 */
public record OperationDependencyRefDto(Long operationId, String operationName, Long groupId, String groupName) {

    public OperationDependencyRefDto(Long operationId, String operationName) {
        this(operationId, operationName, null, null);
    }
}
