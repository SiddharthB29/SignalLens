package com.signallens.demo.client;

import com.signallens.demo.model.SignalLensEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

@Component
public class SignalLensClient {

    private static final Logger logger =
            LoggerFactory.getLogger(SignalLensClient.class);

    private final RestClient restClient;
    private final String ingestionUrl;

    public SignalLensClient(
            RestClient.Builder restClientBuilder,
            @Value("${signallens.ingestion.url}") String ingestionUrl) {

        this.restClient = restClientBuilder.build();
        this.ingestionUrl = ingestionUrl;
    }

    public void sendEvent(SignalLensEvent event) {

        try {
            restClient.post()
                    .uri(ingestionUrl)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(event)
                    .retrieve()
                    .toBodilessEntity();

            logger.info(
                    "Event successfully submitted to SignalLens. Event ID: {}",
                    event.eventId()
            );

        } catch (Exception exception) {
            logger.error(
                    "Failed to submit event to SignalLens. Event ID: {}",
                    event.eventId(),
                    exception
            );
        }
    }
}