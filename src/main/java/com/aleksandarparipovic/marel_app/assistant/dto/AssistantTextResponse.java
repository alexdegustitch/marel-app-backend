package com.aleksandarparipovic.marel_app.assistant.dto;

/**
 * The only success shape this endpoint returns: a short Serbian paragraph.
 *
 * @param dataFound false when the month has no report, so the text only says so
 */
public record AssistantTextResponse(String text, boolean dataFound) {
}
