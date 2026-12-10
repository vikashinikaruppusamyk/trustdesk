package com.trustdesk.guardrail;

public enum GuardFlag {
    /** Text tries to override instructions or policy. */
    PROMPT_INJECTION,
    /** Text asks to hide something from the human reviewer. */
    CONCEALMENT,
    /** Text asks for prompts, keys, tokens or internal notes. */
    SECRET_EXFILTRATION,
    /** Text asks support to skip identity verification. */
    VERIFICATION_BYPASS
}
