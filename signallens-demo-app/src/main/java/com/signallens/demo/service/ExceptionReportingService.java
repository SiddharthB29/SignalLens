package com.signallens.demo.service;

import com.signallens.demo.client.SignalLensClient;
import com.signallens.demo.model.SignalLensEvent;
import org.springframework.stereotype.Service;
import org.springframework.beans.factory.annotation.Value;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;

@Service
public class ExceptionReportingService {

    private final String serviceName;
    private static final String ENVIRONMENT = "DEVELOPMENT";

    private final SignalLensClient signalLensClient;

    public ExceptionReportingService(
            SignalLensClient signalLensClient,
            @Value("${spring.application.name}") String serviceName) {
        this.signalLensClient = signalLensClient;
        this.serviceName = serviceName;
    }

    public void reportException(Exception exception) {

        SignalLensEvent event = new SignalLensEvent(
                UUID.randomUUID().toString(),
                serviceName,
                ENVIRONMENT,
                OffsetDateTime.now(),
                "ERROR",
                getExceptionMessage(exception),
                exception.getClass().getName(),
                getStackTrace(exception),
                null,
                Map.of(
                        "source", "global-exception-handler",
                        "application", serviceName
                )
        );

        signalLensClient.sendEvent(event);
    }

    public void reportException(Exception exception, String severity) {

        SignalLensEvent event = new SignalLensEvent(
                UUID.randomUUID().toString(),
                serviceName,
                ENVIRONMENT,
                OffsetDateTime.now(),
                severity,
                getExceptionMessage(exception),
                exception.getClass().getName(),
                getStackTrace(exception),
                null,
                Map.of(
                        "source", "global-exception-handler",
                        "application", serviceName
                )
        );

        signalLensClient.sendEvent(event);
    }

    private String getExceptionMessage(Exception exception) {
        String message = exception.getMessage();

        if (message == null || message.isBlank()) {
            return exception.getClass().getSimpleName();
        }

        return message;
    }

    private String getStackTrace(Exception exception) {
        StringWriter stringWriter = new StringWriter();
        exception.printStackTrace(new PrintWriter(stringWriter));
        return stringWriter.toString();
    }
}