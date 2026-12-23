package com.knowledge.app.speech;

import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

/** Reads a saved text aloud. The kind is principle, expression or profile (by person id). */
@RestController
@RequestMapping("/api/speech/{kind}/{id}")
class SpeechController {
    /** @param recorded whether a recording was to be expected, so that its absence is worth mentioning */
    record Script(String text, boolean recorded) {}

    private final SpeechService service;

    SpeechController(SpeechService service) {
        this.service = service;
    }

    /** Returned as a file resource because iPhones ask for audio in ranges. */
    @GetMapping
    ResponseEntity<Resource> recording(@PathVariable String kind, @PathVariable long id) {
        return ResponseEntity.ok().contentType(MediaType.parseMediaType("audio/mpeg"))
                .cacheControl(CacheControl.noCache())
                .body(new FileSystemResource(service.recording(kind, id)));
    }

    /** For the browser's own voice, when there is no recording. */
    @GetMapping("/text")
    Script text(@PathVariable String kind, @PathVariable long id) {
        return new Script(service.text(kind, id), service.hasRecordedVoice());
    }
}
