package com.signallens.demo.controller;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import com.signallens.demo.service.ExceptionReportingService;

@RestController
@RequestMapping("/demo")
public class DemoFailureController {

    private final ExceptionReportingService reportingService;

    public DemoFailureController(ExceptionReportingService reportingService) {
        this.reportingService = reportingService;
    }

    @GetMapping("/severity-test")
    public String triggerSeverityTest() {
        IllegalStateException exception = new IllegalStateException(
                "Severity independence verification"
        );

        reportingService.reportException(exception, "WARN");
        reportingService.reportException(exception, "ERROR");

        return "Two events submitted with different severities";
    }

    @GetMapping("/failure")
    public String triggerFailure() {
        throw new IllegalStateException(
                "This is a deliberate failure from the SignalLens demo application"
        );
    }
    @GetMapping("/null-pointer")
    public String triggerNullPointerFailure() {
        throw new NullPointerException(
                "This is a deliberate null pointer failure from the SignalLens demo application"
        );
    }

    @GetMapping("/case-normalization")
    public String triggerCaseNormalizationFailure() {
        throw new IllegalStateException(
                "DATABASE CONNECTION FAILED"
        );
    }

    @GetMapping("/case-normalization-lower")
    public String triggerLowercaseFailure() {
        throw new IllegalStateException(
                "database connection failed"
        );
    }

    @GetMapping("/whitespace-normalization")
    public String triggerWhitespaceNormalizationFailure() {
        throw new IllegalStateException(
                "  DATABASE   CONNECTION    FAILED  "
        );
    }

    @GetMapping("/numeric-variation")
    public String triggerNumericVariationFailure() {
        throw new IllegalStateException(
                "Database connection failed for user 12345"
        );
    }

    @GetMapping("/numeric-variation-second")
    public String triggerSecondNumericVariationFailure() {
        throw new IllegalStateException(
                "Database connection failed for user 67890"
        );
    }

    @GetMapping("/exception-type-illegal-state")
    public String triggerIllegalStateException() {
        throw new IllegalStateException(
                "Exception type independence verification"
        );
    }

    @GetMapping("/exception-type-null-pointer")
    public String triggerNullPointerException() {
        throw new NullPointerException(
                "Exception type independence verification"
        );
    }
}