package com.aleksandarparipovic.marel_app.user.activity;

import java.util.List;

/** One page of the feed; {@code nextCursor} goes back as {@code ?before=}, null when there is no more. */
public record ActivityPageDto(List<ActivityEventDto> items, String nextCursor) {
}
