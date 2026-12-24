package io.github.brunocorreiadev.docgen.backend.agents;

import io.github.brunocorreiadev.docgen.backend.memory.MemoryCategory;

/** A note the Memory Agent proposes. Written by the model: checked before it is kept. */
record NoteDraft(MemoryCategory category, String title, String body) {}
