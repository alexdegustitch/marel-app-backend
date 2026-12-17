package com.aleksandarparipovic.marel_app.assistant.dto;

/**
 * Sparky's final natural-language answer for one chat turn.
 *
 * @param dataFound true when the queries behind the answer returned figures, false
 *                  when they all came back empty or the model says it has no
 *                  answer, null when there is nothing to go by (small talk, a
 *                  failed lookup)
 */
public record ChatResponse(String reply, Boolean dataFound) {
}
