package io.github.brunocorreiadev.docgen.backend.memory;

import java.util.List;

/**
 * What a note is about (D-45). Each category belongs to one group of the request (global, project,
 * decisions, operational, agents), has a fixed folder in the vault's {@code DocGen/} namespace and
 * a rule about the project it names.
 */
public enum MemoryCategory {
  PREFERENCE(Group.GLOBAL, ProjectRule.NONE),
  PRINCIPLE(Group.GLOBAL, ProjectRule.NONE),
  CONVENTION(Group.GLOBAL, ProjectRule.NONE),
  OBJECTIVE(Group.PROJECT, ProjectRule.REQUIRED),
  STACK(Group.PROJECT, ProjectRule.REQUIRED),
  ARCHITECTURE(Group.PROJECT, ProjectRule.REQUIRED),
  CONTEXT(Group.PROJECT, ProjectRule.REQUIRED),
  DECISION(Group.DECISIONS, ProjectRule.REQUIRED),
  PROGRESS(Group.OPERATIONAL, ProjectRule.OPTIONAL),
  PROBLEM(Group.OPERATIONAL, ProjectRule.OPTIONAL),
  SESSION(Group.OPERATIONAL, ProjectRule.OPTIONAL),
  AGENT(Group.AGENTS, ProjectRule.NONE);

  /** The groups of the request (section 10), which decide the folder. */
  public enum Group {
    GLOBAL,
    PROJECT,
    DECISIONS,
    OPERATIONAL,
    AGENTS
  }

  /** Whether a note of the category names a project. */
  public enum ProjectRule {
    NONE,
    REQUIRED,
    OPTIONAL
  }

  /** The folder of the project notes inside {@code DocGen/}. */
  static final String PROJECTS_FOLDER = "Projects";

  /** The folders DocGen creates in {@code DocGen/} when a vault is connected (target §7.2). */
  static final List<String> TOP_FOLDERS = List.of("Global", PROJECTS_FOLDER, "Agents", "Sessions");

  private final Group group;
  private final ProjectRule projectRule;

  MemoryCategory(Group group, ProjectRule projectRule) {
    this.group = group;
    this.projectRule = projectRule;
  }

  public Group group() {
    return group;
  }

  public ProjectRule projectRule() {
    return projectRule;
  }

  /**
   * The folder of a note of this category inside {@code DocGen/}, '/'-separated.
   *
   * @param projectFolder the project's folder name; ignored by the categories without a project
   */
  String folder(String projectFolder) {
    return switch (group) {
      case GLOBAL -> "Global";
      case PROJECT -> PROJECTS_FOLDER + "/" + projectFolder;
      case DECISIONS -> PROJECTS_FOLDER + "/" + projectFolder + "/Decisions";
      case OPERATIONAL -> "Sessions";
      case AGENTS -> "Agents";
    };
  }
}
