package io.smart.gateway.service.Model;

import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class IdempotencyRecord {

    private int status;
    private Map<String, List<String>> headers = new LinkedHashMap<String, List<String>>();
    private String bodyBase64;
}
