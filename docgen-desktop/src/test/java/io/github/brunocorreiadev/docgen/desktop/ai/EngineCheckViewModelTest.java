package io.github.brunocorreiadev.docgen.desktop.ai;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.brunocorreiadev.docgen.backend.concurrency.BackgroundTaskExecutor;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.ErrorCode;
import io.github.brunocorreiadev.docgen.backend.engine.EngineDiagnostics.EchoOutcome;
import io.github.brunocorreiadev.docgen.backend.engine.EngineException;
import io.github.brunocorreiadev.docgen.backend.engine.EngineStatus;
import io.github.brunocorreiadev.docgen.backend.engine.EngineStatus.State;
import io.github.brunocorreiadev.docgen.backend.engine.EngineUnavailableException;
import io.github.brunocorreiadev.docgen.desktop.ai.EngineCheckViewModel.EchoService;
import io.github.brunocorreiadev.docgen.desktop.ai.EngineCheckViewModel.Outcome;
import io.github.brunocorreiadev.docgen.desktop.i18n.Messages;
import io.github.brunocorreiadev.docgen.desktop.ui.UiTaskRunner;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class EngineCheckViewModelTest {

  private static final EngineStatus AVAILABLE = new EngineStatus(State.AVAILABLE, null, "0.1.0");

  private final BackgroundTaskExecutor background = new BackgroundTaskExecutor();
  // A direct UI executor: callbacks run on the background thread, which is enough here because
  // the view model has no thread checks of its own.
  private final UiTaskRunner runner = new UiTaskRunner(background, Runnable::run);
  private final Messages messages = Messages.forLocale(Locale.ENGLISH);

  @AfterEach
  void tearDown() {
    background.close();
  }

  private EngineCheckViewModel viewModel(EngineStatus status, EchoService echo) {
    return new EngineCheckViewModel(status, echo, runner, messages);
  }

  @Test
  void describesTheEngineStatus() {
    EngineCheckViewModel vm = viewModel(AVAILABLE, text -> null);

    assertThat(vm.statusTextProperty().get()).isEqualTo("Engine: available (version 0.1.0)");

    vm.updateStatus(new EngineStatus(State.RESTARTING, "exited with 1", null));

    assertThat(vm.statusTextProperty().get()).isEqualTo("Engine: restarting after a failure");
    assertThat(vm.canCheckBinding().get()).isFalse();
  }

  @Test
  void everyEngineStateHasATextInEveryLocale() {
    for (Locale locale : Messages.SUPPORTED_LOCALES) {
      Messages localized = Messages.forLocale(locale);
      for (State state : State.values()) {
        assertThat(localized.get("ai.engine.state." + state.name()))
            .as("%s in %s", state, locale)
            .isNotBlank();
      }
    }
  }

  @Test
  void doesNotCheckWhenTheEngineIsNotAvailable() throws Exception {
    AtomicInteger calls = new AtomicInteger();
    EngineCheckViewModel vm =
        viewModel(
            new EngineStatus(State.NOT_CONFIGURED, "none", null),
            text -> {
              calls.incrementAndGet();
              return null;
            });

    vm.runCheck().get(5, TimeUnit.SECONDS);

    assertThat(calls).hasValue(0);
    assertThat(vm.outcomeProperty().get()).isEqualTo(Outcome.NONE);
  }

  @Test
  void showsWhatTheEngineSentBack() throws Exception {
    AtomicReference<String> sent = new AtomicReference<>();
    EngineCheckViewModel vm =
        viewModel(
            AVAILABLE,
            text -> {
              sent.set(text);
              return new EchoOutcome(UUID.randomUUID(), text, "fake");
            });

    vm.runCheck().get(5, TimeUnit.SECONDS);

    assertThat(sent.get()).isEqualTo("DocGen: connection test");
    assertThat(vm.outcomeProperty().get()).isEqualTo(Outcome.SUCCESS);
    assertThat(vm.resultTextProperty().get())
        .isEqualTo("The engine replied: \"DocGen: connection test\" (provider \"fake\").");
    assertThat(vm.runningProperty().get()).isFalse();
    assertThat(vm.canCheckBinding().get()).isTrue();
  }

  @Test
  void explainsThatTheRestOfTheAppWorksWhenTheEngineIsUnavailable() throws Exception {
    EngineCheckViewModel vm =
        viewModel(
            AVAILABLE,
            text -> {
              throw new EngineUnavailableException("engine is not available (RESTARTING)");
            });

    vm.runCheck().get(5, TimeUnit.SECONDS);

    assertThat(vm.outcomeProperty().get()).isEqualTo(Outcome.FAILURE);
    assertThat(vm.resultTextProperty().get())
        .isEqualTo("The engine is not available. The rest of DocGen keeps working.");
  }

  @Test
  void showsTheErrorCodeButNotTheEngineMessage() throws Exception {
    EngineCheckViewModel vm =
        viewModel(
            AVAILABLE,
            text -> {
              throw new EngineException(ErrorCode.TIMEOUT, "no event for 60s at /v1/echo");
            });

    vm.runCheck().get(5, TimeUnit.SECONDS);

    assertThat(vm.outcomeProperty().get()).isEqualTo(Outcome.FAILURE);
    assertThat(vm.resultTextProperty().get()).contains("(TIMEOUT)").doesNotContain("/v1/echo");
  }

  @Test
  void allowsOneCheckAtATime() throws Exception {
    CountDownLatch release = new CountDownLatch(1);
    AtomicInteger calls = new AtomicInteger();
    EngineCheckViewModel vm =
        viewModel(
            AVAILABLE,
            text -> {
              calls.incrementAndGet();
              try {
                release.await(5, TimeUnit.SECONDS);
              } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
              }
              return new EchoOutcome(UUID.randomUUID(), text, "fake");
            });

    var first = vm.runCheck();
    assertThat(vm.runningProperty().get()).isTrue();
    assertThat(vm.canCheckBinding().get()).isFalse();
    assertThat(vm.resultTextProperty().get()).isEqualTo("Testing…");

    vm.runCheck().get(5, TimeUnit.SECONDS);
    release.countDown();
    first.get(5, TimeUnit.SECONDS);

    assertThat(calls).hasValue(1);
    assertThat(vm.outcomeProperty().get()).isEqualTo(Outcome.SUCCESS);
  }
}
