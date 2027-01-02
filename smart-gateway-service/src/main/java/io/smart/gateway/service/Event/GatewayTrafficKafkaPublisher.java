package io.smart.gateway.service.Event;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

@Component
public class GatewayTrafficKafkaPublisher {

    private static final Logger log = LoggerFactory.getLogger(GatewayTrafficKafkaPublisher.class);

    private final KafkaTemplate<String, String> kafkaTemplate;
    private final ObjectMapper objectMapper;
    private final String topic;

    public GatewayTrafficKafkaPublisher(KafkaTemplate<String, String> kafkaTemplate,
                                        ObjectMapper objectMapper,
                                        @Value("${gateway.kafka.traffic-topic}") String topic) {
        this.kafkaTemplate = kafkaTemplate;
        this.objectMapper = objectMapper;
        this.topic = topic;
    }

    public void publish(GatewayTrafficEvent event) {
        String organizationPart = event.getOrganizationId() == null
                ? "unknown"
                : event.getOrganizationId().toString();
        String routePart = event.getRouteId() == null
                ? "unmatched"
                : event.getRouteId();
        String key = organizationPart + ":" + routePart;

        try {
            String payload = objectMapper.writeValueAsString(event);
            kafkaTemplate.send(topic, key, payload)
                    .whenComplete((result, exception) -> {
                        if(exception != null) {
                            log.warn("Could not publish gateway traffic event {}", event.getEventId(), exception);
                        }
                    });
        }
        catch(Exception exception) {
            log.warn("Could not serialize gateway traffic event {}", event.getEventId(), exception);
        }
    }
}
