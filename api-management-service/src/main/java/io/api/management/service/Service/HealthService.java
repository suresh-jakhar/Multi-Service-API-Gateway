package io.api.management.service.Service;

import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

@RequiredArgsConstructor
@Service
public class HealthService {

    private static final Logger log = LoggerFactory.getLogger(HealthService.class);

    private final JdbcTemplate jdbcTemplate;

    public String getHealth(){
        String databaseStatus = "DOWN";

        try{
            Integer result = jdbcTemplate.queryForObject("SELECT 1", Integer.class);
            if(Integer.valueOf(1).equals(result)){
                databaseStatus = "UP";
            }
        }catch (Exception e){
            log.warn("MySQL health check failed: {}", e.getMessage());
        }

        return databaseStatus;
    }
}
