package io.github.brunocorreiadev.docgen.backend.agents;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/** Who works on what now, and the two activity lines around each piece of work. */
@Component
class AgentDesk {

  private static final Logger log = LoggerFactory.getLogger(AgentDesk.class);

  private final AgentActivityLog activity;

  /** What each agent works on now, by agent id. */
  private final Map<String, UUID> working = new ConcurrentHashMap<>();

  AgentDesk(AgentActivityLog activity) {
    this.activity = activity;
  }

  interface Work<T> {
    T run();
  }

  /** The task {@code agent} works on, or null. */
  UUID taskOf(AgentDefinition agent) {
    return working.get(agent.id());
  }

  void sit(AgentDefinition agent, UUID taskId) {
    working.put(agent.id(), taskId);
  }

  /** The run is over, however it ended. */
  void clear() {
    working.clear();
  }

  /** Runs a piece of an agent's work between its two activity lines, whatever its end. */
  <T> T doing(UUID taskId, AgentDefinition agent, String what, Work<T> work) {
    sit(agent, taskId);
    activity.started(taskId, agent, what);
    String end = "stopped";
    try {
      T result = work.run();
      end = "done";
      return result;
    } catch (AgentPause e) {
      end = "waiting for the user";
      throw e;
    } catch (AgentFailure e) {
      end = "failed (" + e.code() + ")";
      throw e;
    } finally {
      working.remove(agent.id(), taskId);
      try {
        activity.finished(taskId, agent, what + ": " + end);
      } catch (RuntimeException e) {
        // The project, and the task with it, may be gone after a cancellation.
        log.debug("Could not record the end of {} on task {}", agent.id(), taskId, e);
      }
    }
  }
}
