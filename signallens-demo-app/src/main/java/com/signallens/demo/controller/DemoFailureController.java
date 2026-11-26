package com.signallens.demo.controller;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/demo")
public class DemoFailureController {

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
}