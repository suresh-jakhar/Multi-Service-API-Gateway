package io.smart.gateway.service.Service;

import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;

@Service
public class GatewayService {

    public ResponseEntity<byte[]> handle(HttpServletRequest request){

        return null;
    }
}
