package com.knowledge.app.research;

import java.util.List;
import java.util.function.Consumer;

public interface PersonResearcher {
    /** An article that may be about the person. The user decides, because names are shared. */
    record Candidate(String title, String description) {}

    List<Candidate> search(String name);

    /**
     * Can take minutes.
     * @param quotes wordings saved for the person, to look up
     * @param progress receives the first part of the profile as soon as it is ready
     * @return the complete Markdown profile
     */
    String research(String title, List<String> quotes, Consumer<String> progress);

    /** The message is meant for the user. */
    class ResearchException extends RuntimeException {
        public ResearchException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
