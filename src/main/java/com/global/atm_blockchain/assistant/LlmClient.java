package com.global.atm_blockchain.assistant;

/**
 * A language model, as the assistant needs it. It can answer, or suggest a payment;
 * it cannot make one.
 */
public interface LlmClient {

    /** What the model came back with: text, a suggested payment, or both. */
    record Answer(String text, Suggestion suggestion) {}

    /** A payment the model thinks the user asked for. Nothing in it has been checked. */
    record Suggestion(String action, String amount, String currency, String target) {}

    boolean configured();

    /** @throws LlmUnavailableException if no answer could be had */
    Answer ask(String instructions, String message);
}
