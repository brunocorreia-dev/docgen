package io.github.brunocorreiadev.docgen.api.memory;

import io.github.brunocorreiadev.docgen.api.error.ApiException;
import io.github.brunocorreiadev.docgen.api.error.ErrorCode;
import io.github.brunocorreiadev.docgen.api.model.MemoryStatusView;
import io.github.brunocorreiadev.docgen.api.model.NoteCreate;
import io.github.brunocorreiadev.docgen.api.model.NoteDetailView;
import io.github.brunocorreiadev.docgen.api.model.NotePageView;
import io.github.brunocorreiadev.docgen.api.model.NoteUpdate;
import io.github.brunocorreiadev.docgen.api.model.SearchResultView;
import io.github.brunocorreiadev.docgen.api.model.SyncReportView;
import io.github.brunocorreiadev.docgen.api.model.VaultConnect;
import io.github.brunocorreiadev.docgen.api.model.VaultConnectedView;
import io.github.brunocorreiadev.docgen.backend.memory.MemoryCategory;
import io.github.brunocorreiadev.docgen.backend.memory.MemorySearch;
import io.github.brunocorreiadev.docgen.backend.memory.MemoryService;
import io.github.brunocorreiadev.docgen.backend.memory.NoteDetail;
import io.github.brunocorreiadev.docgen.backend.memory.NoteQuery;
import io.github.brunocorreiadev.docgen.backend.memory.NoteState;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.net.URI;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * The {@code Memory} resources, on the same {@link MemoryService} as {@code docgen memory}.
 *
 * <p>Everything a client writes here is the user's own act: notes created or edited here have the
 * {@code USER} origin, and approving or rejecting a proposal is the user's decision on what an
 * agent wrote (D-45). Agents write through the Core, never through this API. The note bodies this
 * API returns are untrusted text from the user, the agents and the vault.
 */
@RestController
@RequestMapping("/api/v1/memory")
class MemoryController {

  private final MemoryService memory;

  MemoryController(MemoryService memory) {
    this.memory = memory;
  }

  /** The vault and the note counts. A vault not scanned for a while is scanned first. */
  @GetMapping
  MemoryStatusView status() {
    return MemoryStatusView.of(memory.status());
  }

  /**
   * Connects a vault, or changes the included folders of the connected one. PUT because the vault
   * is a single resource the request replaces: sending the same request again changes nothing (the
   * notes were exported the first time).
   */
  @PutMapping("/vault")
  VaultConnectedView connect(@Valid @RequestBody VaultConnect body) {
    return VaultConnectedView.of(memory.connect(body.connection()));
  }

  /** DocGen forgets the vault; its files stay untouched. */
  @DeleteMapping("/vault")
  MemoryStatusView disconnect() {
    return MemoryStatusView.of(memory.disconnect());
  }

  /** Scans the vault now, for a change made in Obsidian the client wants to see at once. */
  @PostMapping("/vault/sync")
  SyncReportView sync() {
    return SyncReportView.of(memory.sync());
  }

  @GetMapping("/search")
  SearchResultView search(
      @RequestParam @NotBlank @Size(max = MemorySearch.MAX_TEXT_LENGTH) String q,
      @RequestParam(required = false) UUID projectId,
      @RequestParam(required = false) MemoryCategory category,
      @RequestParam(defaultValue = "10") @Min(1) @Max(MemorySearch.MAX_LIMIT) int limit) {
    return SearchResultView.of(memory.search(new MemorySearch(q, projectId, category, limit)));
  }

  @GetMapping("/notes")
  NotePageView list(
      @RequestParam(required = false) @Size(max = 1024) String cursor,
      @RequestParam(defaultValue = "20") @Min(1) @Max(NoteQuery.MAX_LIMIT) int limit,
      @RequestParam(required = false) UUID projectId,
      @RequestParam(required = false) MemoryCategory category,
      @RequestParam(required = false) NoteState state,
      @RequestParam(required = false)
          @Size(min = 1, max = NoteQuery.MAX_ID_PREFIX_LENGTH)
          @Pattern(regexp = "[0-9a-fA-F-]*", message = "must hold only hex digits and dashes")
          String idPrefix) {
    return NotePageView.of(
        memory.list(new NoteQuery(projectId, category, state, idPrefix, limit, cursor)));
  }

  /** 201 with the new note and its URL in {@code Location}. */
  @PostMapping("/notes")
  ResponseEntity<NoteDetailView> create(@Valid @RequestBody NoteCreate body) {
    NoteDetail created = memory.create(body.content());
    return ResponseEntity.created(URI.create("/api/v1/memory/notes/" + created.info().id()))
        .body(NoteDetailView.of(created));
  }

  @GetMapping("/notes/{noteId}")
  NoteDetailView get(@PathVariable UUID noteId) {
    return NoteDetailView.of(memory.get(noteId));
  }

  @PatchMapping("/notes/{noteId}")
  NoteDetailView update(@PathVariable UUID noteId, @Valid @RequestBody NoteUpdate body) {
    if (body.isEmpty()) {
      throw new ApiException(
          ErrorCode.VALIDATION_FAILED, "Send at least one field to change: title or body.");
    }
    return NoteDetailView.of(memory.update(noteId, body.change()));
  }

  /**
   * Approves a proposal. A new note becomes active (and goes to the vault, if one is connected); a
   * revision is applied to its note and disappears. The answer is the note that is now active.
   */
  @PostMapping("/notes/{noteId}/approve")
  NoteDetailView approve(@PathVariable UUID noteId) {
    return NoteDetailView.of(memory.approve(noteId));
  }

  /** Deletes the proposal; the audit trail keeps the decision. */
  @PostMapping("/notes/{noteId}/reject")
  ResponseEntity<Void> reject(@PathVariable UUID noteId) {
    memory.reject(noteId);
    return ResponseEntity.noContent().build();
  }
}
