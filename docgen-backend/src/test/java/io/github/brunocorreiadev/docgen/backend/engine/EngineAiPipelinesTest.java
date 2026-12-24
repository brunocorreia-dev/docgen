package io.github.brunocorreiadev.docgen.backend.engine;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.AgentContextItem;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.AgentContextKind;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.AgentStepRequest;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.AgentTool;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.ChangeAction;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.ChatMessage;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.ChatRequest;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.ChatResult;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.ChatRole;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.CodeAnalysisRequest;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.CodeAnalysisResult;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.CodeFinding;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.ContextFile;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.ContextPackage;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.DebuggerStepResult;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.DocumentKind;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.DocumentRequest;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.DocumentResult;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.DocumenterStepResult;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.ErrorCode;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.ExecutorStepRequest;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.ExecutorStepResult;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.FileChange;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.FindingSeverity;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.InferenceParameters;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.InferenceTestRequest;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.InferenceTestResult;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.MemoryNotesRequest;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.MemoryNotesResult;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.ModelInfo;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.ModelPullRequest;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.ModelPullResult;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.NoteCategory;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.PlannerStepRequest;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.PlannerStepResult;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.ProposedNote;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.ProposedStep;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.ResultEvent;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.ReviewerStepResult;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.StreamEvent;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.TextEdit;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.TokenEvent;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.ToolCall;
import io.github.brunocorreiadev.docgen.backend.engine.EngineStatus.State;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * Contract 1.2 end to end: this client against the real engine running its fake model provider, so
 * no Ollama is needed (EP04-T08, EP06-T10).
 */
class EngineAiPipelinesTest {

  private static final String MODEL = "fake-model";
  private static final ContextPackage CONTEXT =
      new ContextPackage(
          List.of(
              new ContextFile(
                  "pom.xml",
                  "<project><groupId>org.example</groupId><artifactId>sample</artifactId>"
                      + "<version>1.0.0</version></project>",
                  null),
              new ContextFile(
                  "src/main/java/org/example/App.java",
                  "package org.example;\nclass App {}\n",
                  null)));

  private static EngineProcessManager engine;

  @BeforeAll
  static void start() {
    engine = new EngineProcessManager(TestEngines.properties(TestEngines.fakeProviderEngine()));
    assertThat(engine.start().state()).isEqualTo(State.AVAILABLE);
  }

  @AfterAll
  static void stop() {
    if (engine != null) {
      engine.close();
    }
  }

  private static EngineClient client() {
    return engine.client();
  }

  @Test
  void healthReportsTheProvider() {
    assertThat(client().health().contractVersion()).isEqualTo("1.7");
    assertThat(client().health().providers()).isNotEmpty();
  }

  @Test
  void listsDescribesPullsAndDeletesModels() {
    assertThat(client().listModels().models()).extracting(ModelInfo::name).contains(MODEL);
    assertThat(client().modelDetails(MODEL).name()).isEqualTo(MODEL);
    assertThatThrownBy(() -> client().modelDetails("missing:1b"))
        .isInstanceOfSatisfying(
            EngineException.class, e -> assertThat(e.code()).isEqualTo(ErrorCode.MODEL_NOT_FOUND));

    List<StreamEvent> events = new ArrayList<>();
    UUID pull = UUID.randomUUID();
    ResultEvent result = client().pullModel(new ModelPullRequest(pull, "pulled:1b"), events::add);

    assertThat(EngineContract.payload(result, ModelPullResult.class).status()).isEqualTo("success");
    assertThat(events.size()).isGreaterThan(1);
    assertThat(client().listModels().models()).extracting(ModelInfo::name).contains("pulled:1b");
    assertThat(client().deleteModel("pulled:1b").status()).isEqualTo("deleted");
    assertThat(client().listModels().models())
        .extracting(ModelInfo::name)
        .doesNotContain("pulled:1b");
  }

  @Test
  void inferenceTestReturnsTextAndMetrics() {
    ResultEvent result =
        client()
            .inferenceTest(
                new InferenceTestRequest(
                    UUID.randomUUID(), MODEL, null, new InferenceParameters(0.0, null, 42)),
                event -> {});

    InferenceTestResult test = EngineContract.payload(result, InferenceTestResult.class);
    assertThat(test.text()).isNotBlank();
    assertThat(test.metrics().totalDurationMs()).isNotNegative();
    assertThat(result.provenance().promptVersion()).isEqualTo("inference-test-v1");
  }

  @Test
  void aPlannerStepAsksForToolsAndThenPlans() {
    PlannerStepResult first = plannerStep(List.of(), 3);
    PlannerStepResult second =
        plannerStep(
            List.of(new AgentContextItem(AgentContextKind.TOOL_RESULT, "list_files", "pom.xml")),
            2);
    PlannerStepResult last = plannerStep(List.of(), 1);

    assertThat(first.toolCalls()).containsExactly(new ToolCall("list_files", ""));
    assertThat(first.plan()).isNull();
    assertThat(second.toolCalls()).isEmpty();
    assertThat(second.plan().steps()).isNotEmpty();
    // On the last step the engine gives the model no way to ask for a tool.
    assertThat(last.plan()).isNotNull();
  }

  @Test
  void anExecutorStepReadsTheFileAndThenProposesAnEditOfIt() {
    ExecutorStepResult first = executorStep(List.of(), 3);
    ExecutorStepResult second =
        executorStep(
            List.of(
                new AgentContextItem(
                    AgentContextKind.TOOL_RESULT,
                    "read_file \"README.md\"",
                    "Lines 1 to 1 of 1.\n# Sample\n")),
            2);

    assertThat(first.toolCalls()).containsExactly(new ToolCall("read_file", "README.md"));
    assertThat(first.changeSet()).isNull();
    assertThat(second.toolCalls()).isEmpty();
    FileChange change = second.changeSet().changes().getFirst();
    assertThat(change.action()).isEqualTo(ChangeAction.MODIFY);
    assertThat(change.content()).isNull();
    assertThat(change.edits()).extracting(TextEdit::find).containsExactly("# Sample");
  }

  @Test
  void theClosingAgentsAnswerWithTheirOutcomes() {
    AgentStepRequest request =
        new AgentStepRequest(
            UUID.randomUUID(),
            MODEL,
            "sample",
            "Describe the project",
            null,
            List.of(new AgentTool("read_file", "Reads a file.")),
            List.of(
                new AgentContextItem(AgentContextKind.CHANGE, "README.md", "+Sample"),
                new AgentContextItem(AgentContextKind.CHECK, "test: exit code 1", "1 failed")),
            3,
            8192,
            null);

    ReviewerStepResult review =
        EngineContract.payload(
            client().reviewerStep(request, event -> {}), ReviewerStepResult.class);
    DebuggerStepResult diagnosis =
        EngineContract.payload(
            client().debuggerStep(request, event -> {}), DebuggerStepResult.class);
    DocumenterStepResult documentation =
        EngineContract.payload(
            client().documenterStep(request, event -> {}), DocumenterStepResult.class);
    MemoryNotesResult memory =
        EngineContract.payload(
            client()
                .memoryNotes(
                    new MemoryNotesRequest(
                        UUID.randomUUID(),
                        MODEL,
                        "sample",
                        "Describe the project",
                        request.context(),
                        8192,
                        null),
                    event -> {}),
            MemoryNotesResult.class);

    assertThat(review.review().findings())
        .extracting(CodeFinding::severity)
        .containsExactly(FindingSeverity.LOW);
    assertThat(diagnosis.diagnosis().correction().files()).containsExactly("README.md");
    assertThat(documentation.changeSet().changes()).isEmpty();
    assertThat(memory.notes())
        .extracting(ProposedNote::category)
        .containsExactly(NoteCategory.DECISION);
  }

  private static ExecutorStepResult executorStep(List<AgentContextItem> context, int stepsLeft) {
    ResultEvent result =
        client()
            .executorStep(
                new ExecutorStepRequest(
                    UUID.randomUUID(),
                    MODEL,
                    "sample",
                    "Describe the project",
                    new ProposedStep("Change the README", "Describe it.", List.of("README.md")),
                    1,
                    1,
                    null,
                    List.of(new AgentTool("read_file", "Reads a file.")),
                    context,
                    stepsLeft,
                    8192,
                    null),
                event -> {});
    return EngineContract.payload(result, ExecutorStepResult.class);
  }

  private static PlannerStepResult plannerStep(List<AgentContextItem> context, int stepsLeft) {
    ResultEvent result =
        client()
            .plannerStep(
                new PlannerStepRequest(
                    UUID.randomUUID(),
                    MODEL,
                    "sample",
                    "Describe the project",
                    null,
                    List.of(new AgentTool("list_files", "Lists the files.")),
                    context,
                    stepsLeft,
                    8192,
                    null),
                event -> {});
    return EngineContract.payload(result, PlannerStepResult.class);
  }

  @Test
  void codeAnalysisCombinesFactsAndNarrative() {
    ResultEvent result =
        client()
            .codeAnalysis(
                new CodeAnalysisRequest(UUID.randomUUID(), MODEL, "sample", CONTEXT, null, null),
                event -> {});

    CodeAnalysisResult analysis = EngineContract.payload(result, CodeAnalysisResult.class);
    assertThat(analysis.facts().technologies()).extracting("name").contains("Maven");
    assertThat(analysis.narrative().summary()).isNotBlank();
    assertThat(analysis.analyzedFiles()).hasSize(2);
  }

  @Test
  void documentsAreMarkdown() {
    ResultEvent result =
        client()
            .document(
                new DocumentRequest(
                    UUID.randomUUID(), MODEL, DocumentKind.README, "sample", CONTEXT, null, null),
                event -> {});

    DocumentResult document = EngineContract.payload(result, DocumentResult.class);
    assertThat(document.kind()).isEqualTo(DocumentKind.README);
    assertThat(document.markdown()).startsWith("# ");
  }

  @Test
  void chatStreamsTokensAndAnswers() {
    List<StreamEvent> events = new ArrayList<>();
    ResultEvent result =
        client()
            .chat(
                new ChatRequest(
                    UUID.randomUUID(),
                    MODEL,
                    List.of(new ChatMessage(ChatRole.USER, "How is it built?")),
                    CONTEXT,
                    null,
                    null),
                events::add);

    ChatResult chat = EngineContract.payload(result, ChatResult.class);
    assertThat(chat.message().role()).isEqualTo(ChatRole.ASSISTANT);
    assertThat(chat.message().content()).contains("How is it built?");
    assertThat(events).hasAtLeastOneElementOfType(TokenEvent.class);
  }
}
