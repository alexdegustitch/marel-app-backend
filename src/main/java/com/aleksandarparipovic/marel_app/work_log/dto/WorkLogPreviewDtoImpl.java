package com.aleksandarparipovic.marel_app.work_log.dto;

import lombok.AllArgsConstructor;
import lombok.Getter;

import java.time.Instant;

@Getter
@AllArgsConstructor
public class WorkLogPreviewDtoImpl implements WorkLogPreviewDto {
    private final Long id;
    private final Long shiftId;
    private final Long operationId;
    private final String operationName;
    private final Instant startAt;
    private final Instant endAt;
    private final Integer durationMin;
}
