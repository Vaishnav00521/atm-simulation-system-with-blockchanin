package com.global.atm_blockchain.assistant;

/** A language model, as the assistant needs it: a question in, text out. It is given no tools. */
public interface LlmClient {

    boolean configured();

    /** @throws LlmUnavailableException if no answer could be had */
    String ask(String instructions, String message);
}
