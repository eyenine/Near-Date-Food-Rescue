package org.mcfb.rescueroute.api;

import org.mcfb.rescueroute.data.DataLoadException;
import org.mcfb.rescueroute.offers.OfferException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.time.format.DateTimeParseException;
import java.util.Map;

/** Turns business-rule violations into readable 400/503 messages for the UI. */
@RestControllerAdvice
public class ApiErrors {
    @ExceptionHandler({OfferException.class, IllegalArgumentException.class, IllegalStateException.class, DateTimeParseException.class})
    public ResponseEntity<Map<String, String>> bad(RuntimeException e) {
        return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
    }

    @ExceptionHandler(DataLoadException.class)
    public ResponseEntity<Map<String, String>> data(DataLoadException e) {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(Map.of("error", "Data could not be loaded: " + e.getMessage()));
    }
}
