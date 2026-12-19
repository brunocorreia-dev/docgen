package io.github.brunocorreiadev.docgen.backend.ai;

import io.github.brunocorreiadev.docgen.backend.concurrency.ThreadGuard;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.HealthResponse;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.InferenceParameters;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.InferenceTestRequest;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.InferenceTestResult;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.ModelDeleteResponse;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.ModelDetails;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.ModelInfo;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.ModelPullRequest;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.ModelPullResult;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.ProviderStatus;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.StreamEvent;
import io.github.brunocorreiadev.docgen.backend.engine.EngineException;
import io.github.brunocorreiadev.docgen.backend.engine.EngineProcessManager;
import io.github.brunocorreiadev.docgen.backend.engine.EngineUnavailableException;
import io.github.brunocorreiadev.docgen.backend.metrics.MetricsService;
import io.github.brunocorreiadev.docgen.backend.operations.OperationInfo;
import io.github.brunocorreiadev.docgen.backend.operations.OperationService;
import io.github.brunocorreiadev.docgen.backend.settings.Settings;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import org.springframework.stereotype.Service;

/**
 * Local models through the engine: Ollama status, installed models, details, download, removal and
 * an inference test (EP04). Download and removal change the user's machine, so both need an
 * explicit confirmation; every one of these actions is recorded as an operation.
 */
@Service
public class ModelService {

  public static final String PULL = "MODEL_PULL";
  public static final String DELETE = "MODEL_DELETE";
  public static final String INFERENCE_TEST = "INFERENCE_TEST";

  private final EngineProcessManager engine;
  private final AiOperations ai;
  private final OperationService operations;
  private final MetricsService metrics;

  ModelService(
      EngineProcessManager engine,
      AiOperations ai,
      OperationService operations,
      MetricsService metrics) {
    this.engine = engine;
    this.ai = ai;
    this.operations = operations;
    this.metrics = metrics;
  }

  public OllamaStatus status() {
    ThreadGuard.requireNotUiThread("check Ollama");
    HealthResponse health;
    try {
      health = engine.client().health();
    } catch (EngineUnavailableException | EngineException e) {
      return new OllamaStatus(OllamaStatus.State.ENGINE_UNAVAILABLE, null, null, e.getMessage());
    }
    Map<String, ProviderStatus> providers = health.providers();
    if (providers == null || providers.isEmpty()) {
      return new OllamaStatus(OllamaStatus.State.UNAVAILABLE, null, null, "no provider reported");
    }
    Map.Entry<String, ProviderStatus> provider = providers.entrySet().iterator().next();
    ProviderStatus status = provider.getValue();
    OllamaStatus.State state =
        "available".equals(status.status())
            ? OllamaStatus.State.AVAILABLE
            : OllamaStatus.State.UNAVAILABLE;
    if (state == OllamaStatus.State.AVAILABLE) {
      metrics.recordMilestoneOnce(MetricsService.MILESTONE_OLLAMA_OK);
    }
    return new OllamaStatus(state, provider.getKey(), status.version(), status.detail());
  }

  public List<ModelInfo> installed() {
    ThreadGuard.requireNotUiThread("list models");
    return engine.client().listModels().models();
  }

  public ModelDetails details(String name) {
    ThreadGuard.requireNotUiThread("read model details");
    return engine.client().modelDetails(requireName(name));
  }

  /**
   * Downloads a model into Ollama, in the download lane.
   *
   * @param confirmed the user agreed to the download (size and license shown before)
   * @param onEvent progress events, on the lane's thread
   */
  public AiTicket<ModelPullResult> pull(
      String name, boolean confirmed, Consumer<StreamEvent> onEvent) {
    requireName(name);
    if (!confirmed) {
      throw new ConfirmationRequiredException("Downloading a model");
    }
    return ai.submit(
        Lane.DOWNLOAD,
        null,
        PULL,
        name,
        null,
        (client, id, events) ->
            EngineContract.payload(
                client.pullModel(new ModelPullRequest(id, name), events), ModelPullResult.class),
        onEvent);
  }

  /** Removes a model from Ollama; recorded as an operation. */
  public ModelDeleteResponse delete(String name, boolean confirmed) {
    ThreadGuard.requireNotUiThread("delete model");
    requireName(name);
    if (!confirmed) {
      throw new ConfirmationRequiredException("Removing a model");
    }
    OperationInfo operation = operations.create(null, DELETE, name, null);
    operations.start(operation.id());
    try {
      ModelDeleteResponse response = engine.client().deleteModel(name);
      operations.succeed(operation.id());
      return response;
    } catch (EngineUnavailableException e) {
      operations.fail(operation.id(), AiOperations.ENGINE_UNAVAILABLE, e.getMessage());
      throw e;
    } catch (EngineException e) {
      operations.fail(operation.id(), e.code().name(), e.getMessage());
      throw e;
    }
  }

  /** Short fixed prompt that shows whether the model answers, and how fast (inference lane). */
  public AiTicket<InferenceTestResult> inferenceTest(String name, Consumer<StreamEvent> onEvent) {
    requireName(name);
    InferenceParameters parameters = new InferenceParameters(0.0, null, 42);
    return ai.submit(
        Lane.INFERENCE,
        null,
        INFERENCE_TEST,
        name,
        EngineContract.JSON.writeValueAsString(parameters),
        (client, id, events) ->
            EngineContract.payload(
                client.inferenceTest(new InferenceTestRequest(id, name, null, parameters), events),
                InferenceTestResult.class),
        onEvent);
  }

  static String requireName(String name) {
    if (name == null || !Settings.MODEL_NAME.matcher(name).matches()) {
      throw new IllegalArgumentException("Invalid model name");
    }
    return name;
  }
}
