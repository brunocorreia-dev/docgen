package io.github.brunocorreiadev.docgen.backend.knowledge;

import io.github.brunocorreiadev.docgen.backend.files.Inventory;
import io.github.brunocorreiadev.docgen.backend.files.InventoryEntry;
import java.util.List;

/**
 * Builds the {@link ProjectMap} from an inventory. Everything it reads comes through {@code
 * contents}, which is the file guardian in DocGen: what the guardian leaves out does not exist
 * here.
 */
final class ProjectMapper {

  private ProjectMapper() {}

  static ProjectMap map(Inventory inventory, ModuleMapper.Contents contents) {
    List<InventoryEntry> files = inventory.files();
    List<String> paths = files.stream().map(InventoryEntry::path).toList();
    ModuleMapper.Result modules = ModuleMapper.map(paths, contents);
    EntryPoints.Result entryPoints =
        EntryPoints.find(files, modules.modules(), modules.commands(), contents);
    Documentation.Result documentation = Documentation.find(paths, contents);
    return new ProjectMap(
        modules.modules(),
        Languages.of(files),
        Technologies.of(paths, modules.modules()),
        entryPoints.entryPoints(),
        documentation.documents(),
        files.size(),
        files.stream().mapToLong(InventoryEntry::size).sum(),
        inventory.truncated()
            || modules.truncated()
            || entryPoints.truncated()
            || documentation.truncated());
  }
}
