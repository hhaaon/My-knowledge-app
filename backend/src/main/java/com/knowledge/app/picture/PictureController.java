package com.knowledge.app.picture;

import java.time.Duration;

import com.knowledge.app.picture.PictureService.Overview;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
class PictureController {
    private final PictureService service;

    PictureController(PictureService service) {
        this.service = service;
    }

    /** All at once and without the pictures themselves, for lists of principles. */
    @GetMapping("/api/pictures")
    Overview overview() {
        return service.overview();
    }

    /** The address holds the picture's version, so it can be kept for good. */
    @GetMapping("/api/principles/{id}/picture")
    ResponseEntity<byte[]> picture(@PathVariable long id) {
        return ResponseEntity.ok().contentType(MediaType.IMAGE_JPEG)
                .cacheControl(CacheControl.maxAge(Duration.ofDays(365)).cachePrivate().immutable()).body(service.jpeg(id));
    }

    @PostMapping("/api/principles/{id}/picture")
    @ResponseStatus(HttpStatus.ACCEPTED)
    void request(@PathVariable long id) {
        service.request(id);
    }

    @DeleteMapping("/api/principles/{id}/picture")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void remove(@PathVariable long id) {
        service.remove(id);
    }
}
