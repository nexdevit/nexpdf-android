package com.nexdevit.nexpdf;

/** A NexPDF call failed; the message is the engine's error (e.g. a module the license lacks). */
public class NexPdfException extends RuntimeException {
    private static final long serialVersionUID = 1L;

    public NexPdfException(String message) {
        super(message);
    }
}
