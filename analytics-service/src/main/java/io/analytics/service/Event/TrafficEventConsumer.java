package io.analytics.service.Event;

import io.analytics.service.Entity.TrafficEventDocument;
import io.analytics.service.Repository.TrafficEventRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

@Component
public class TrafficEventConsumer {

    private static final Logger log = LoggerFactory.getLogger(TrafficEventConsumer.class);

    private final TrafficEventRepository trafficEventRepository;
    private final ObjectMapper objectMapper;

    public TrafficEventConsumer(TrafficEventRepository trafficEventRepository,
                                ObjectMapper objectMapper) {
        this.trafficEventRepository = trafficEventRepository;
        this.objectMapper = objectMapper;
    }

    @KafkaListener(topics = "${gateway.kafka.traffic-topic}",
            groupId = "${gateway.kafka.traffic-group}")
    public void consume(String payload) {
        TrafficEventDocument document;
        try {
            document = objectMapper.readValue(payload, TrafficEventDocument.class);
        }
        catch(Exception exception) {
            log.warn("Could not deserialize gateway traffic event: {}", payload, exception);
            return;
        }

        if(document == null || document.getEventId() == null || document.getEventId().trim().isEmpty()) {
            log.warn("Skipping gateway traffic event with missing eventId");
            return;
        }

        trafficEventRepository.save(document);
    }
}
