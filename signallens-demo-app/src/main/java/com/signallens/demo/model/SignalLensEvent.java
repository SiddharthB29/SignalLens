package com.signallens.demo.model;

import java.time.OffsetDateTime;
import java.util.Map;

public record SignalLensEvent(

        String eventId,

        String serviceName,

        String environment,

        OffsetDateTime occurredAt,

        String severity,

        String message,

        String exceptionType,

        String stackTrace,

        String traceId,

        Map<String, Object> metadata

) {
}