import { GitBranch, RotateCcw } from 'lucide-react';
import { useMemo } from 'react';
import { Badge } from '@/components/ui/Badge';
import { Button } from '@/components/ui/Button';
import { Panel } from '@/components/ui/Panel';
import { useUiPreferences } from '@/preferences/useUiPreferences';
import type { ArchitectureComponent, ArchitectureRelationship } from '@/types/domain';

const MAX_GRAPH_NODES = 18;
const SVG_WIDTH = 720;
const SVG_HEIGHT = 320;
const NODE_WIDTH = 148;
const NODE_HEIGHT = 40;

export interface ModuleDependencyGraphProps {
  components: ArchitectureComponent[];
  relationships: ArchitectureRelationship[];
  selectedComponentId: string | null;
  onSelectComponent: (componentId: string | null) => void;
}

interface PositionedNode {
  component: ArchitectureComponent;
  x: number;
  y: number;
  degree: number;
}

/**
 * Lightweight interactive SVG dependency graph derived strictly from verified Backend
 * components and internal relationships. Never fabricates edges, and caps rendered nodes
 * to keep large monorepos legible with an accessible interactive fallback list.
 */
export function ModuleDependencyGraph({
  components,
  relationships,
  selectedComponentId,
  onSelectComponent,
}: ModuleDependencyGraphProps) {
  const { t } = useUiPreferences();

  const { nodes, visibleEdges, svgHeight, truncatedCount } = useMemo(() => {
    const degreeMap = new Map<string, number>();
    for (const rel of relationships) {
      degreeMap.set(rel.fromComponentId, (degreeMap.get(rel.fromComponentId) ?? 0) + 1);
      degreeMap.set(rel.toComponentId, (degreeMap.get(rel.toComponentId) ?? 0) + 1);
    }

    const sorted = [...components].sort(
      (a, b) => (degreeMap.get(b.id) ?? 0) - (degreeMap.get(a.id) ?? 0) || a.name.localeCompare(b.name),
    );
    const capped = sorted.slice(0, MAX_GRAPH_NODES);
    const allowedIds = new Set(capped.map((c) => c.id));
    const edges = relationships.filter(
      (rel) => allowedIds.has(rel.fromComponentId) && allowedIds.has(rel.toComponentId),
    );

    const cols = Math.min(4, Math.max(1, Math.ceil(Math.sqrt(capped.length))));
    const rows = Math.max(1, Math.ceil(capped.length / cols));
    const svgHeight = rows <= 1 ? 140 : rows === 2 ? 220 : SVG_HEIGHT;
    const xStep = SVG_WIDTH / (cols + 1);
    const yStep = svgHeight / (rows + 1);

    const positioned: PositionedNode[] = capped.map((component, idx) => {
      const col = idx % cols;
      const row = Math.floor(idx / cols);
      return {
        component,
        x: Math.round((col + 1) * xStep),
        y: Math.round((row + 1) * yStep),
        degree: degreeMap.get(component.id) ?? 0,
      };
    });

    return {
      nodes: positioned,
      visibleEdges: edges,
      svgHeight,
      truncatedCount: Math.max(0, components.length - capped.length),
    };
  }, [components, relationships]);

  const nodeById = useMemo(
    () => new Map(nodes.map((node) => [node.component.id, node])),
    [nodes],
  );

  if (components.length === 0) {
    return null;
  }

  return (
    <Panel
      title={t('architecture.graphTitle')}
      subtitle={`${nodes.length} module(s) · ${visibleEdges.length} verified edge(s) · ${t('architecture.graphSubtitle')}`}
      action={
        <div className="flex items-center gap-2">
          {selectedComponentId && (
            <Button size="sm" variant="ghost" onClick={() => onSelectComponent(null)}>
              <RotateCcw aria-hidden="true" className="h-3.5 w-3.5" />
              {t('architecture.graphReset')}
            </Button>
          )}
          <GitBranch aria-hidden="true" className="h-4 w-4 text-[var(--dg-text-muted)]" />
        </div>
      }
    >
      {truncatedCount > 0 && (
        <div className="mb-2">
          <Badge tone="warning" mono>
            Showing top {MAX_GRAPH_NODES} connected modules ({truncatedCount} more in list below)
          </Badge>
        </div>
      )}

      <div className="overflow-x-auto rounded-[var(--dg-radius-md)] border border-[var(--dg-border-subtle)] bg-[var(--dg-bg-canvas)] p-2">
        <svg
          role="img"
          aria-label={`${t('architecture.graphTitle')} (${nodes.length} modules, ${visibleEdges.length} edges)`}
          viewBox={`0 0 ${SVG_WIDTH} ${svgHeight}`}
          className="h-auto w-full min-w-[520px]"
        >
          <defs>
            <marker
              id="dg-arrow"
              viewBox="0 0 10 10"
              refX="9"
              refY="5"
              markerWidth="6"
              markerHeight="6"
              orient="auto-start-reverse"
            >
              <path d="M 0 1 L 10 5 L 0 9 z" fill="var(--dg-border-strong)" />
            </marker>
            <marker
              id="dg-arrow-active"
              viewBox="0 0 10 10"
              refX="9"
              refY="5"
              markerWidth="6"
              markerHeight="6"
              orient="auto-start-reverse"
            >
              <path d="M 0 1 L 10 5 L 0 9 z" fill="var(--dg-accent)" />
            </marker>
          </defs>

          {/* Directed edges */}
          {visibleEdges.map((edge, idx) => {
            const from = nodeById.get(edge.fromComponentId);
            const to = nodeById.get(edge.toComponentId);
            if (!from || !to) return null;
            const highlighted =
              selectedComponentId !== null &&
              (edge.fromComponentId === selectedComponentId ||
                edge.toComponentId === selectedComponentId);
            const dimmed = selectedComponentId !== null && !highlighted;
            return (
              <line
                key={`${edge.fromComponentId}-${edge.toComponentId}-${idx}`}
                x1={from.x}
                y1={from.y}
                x2={to.x}
                y2={to.y}
                stroke={highlighted ? 'var(--dg-accent)' : 'var(--dg-border-strong)'}
                strokeWidth={highlighted ? 2 : 1.25}
                strokeOpacity={dimmed ? 0.2 : 0.85}
                markerEnd={highlighted ? 'url(#dg-arrow-active)' : 'url(#dg-arrow)'}
              />
            );
          })}

          {/* Module nodes */}
          {nodes.map((node) => {
            const isSelected = selectedComponentId === node.component.id;
            const isNeighbor =
              selectedComponentId !== null &&
              visibleEdges.some(
                (edge) =>
                  (edge.fromComponentId === selectedComponentId &&
                    edge.toComponentId === node.component.id) ||
                  (edge.toComponentId === selectedComponentId &&
                    edge.fromComponentId === node.component.id),
              );
            const dimmed = selectedComponentId !== null && !isSelected && !isNeighbor;
            const shortName =
              node.component.name.length > 19
                ? `${node.component.name.slice(0, 18)}…`
                : node.component.name;

            return (
              <g
                key={node.component.id}
                transform={`translate(${node.x - NODE_WIDTH / 2}, ${node.y - NODE_HEIGHT / 2})`}
                onClick={() => onSelectComponent(isSelected ? null : node.component.id)}
                className="cursor-pointer"
                opacity={dimmed ? 0.45 : 1}
              >
                <rect
                  width={NODE_WIDTH}
                  height={NODE_HEIGHT}
                  rx="6"
                  fill={isSelected ? 'var(--dg-accent-muted)' : 'var(--dg-bg-surface)'}
                  stroke={
                    isSelected
                      ? 'var(--dg-accent)'
                      : isNeighbor
                        ? 'var(--dg-info)'
                        : 'var(--dg-border-default)'
                  }
                  strokeWidth={isSelected ? 2 : 1}
                />
                <text
                  x={NODE_WIDTH / 2}
                  y="17"
                  textAnchor="middle"
                  fill="var(--dg-text-primary)"
                  fontSize="11"
                  fontWeight="600"
                  fontFamily="var(--dg-font-mono)"
                >
                  {shortName}
                </text>
                <text
                  x={NODE_WIDTH / 2}
                  y="31"
                  textAnchor="middle"
                  fill="var(--dg-text-muted)"
                  fontSize="9"
                  fontFamily="var(--dg-font-sans)"
                >
                  {node.component.kind} · {node.degree} edge(s)
                </text>
              </g>
            );
          })}
        </svg>
      </div>

      {/* Accessible keyboard selector fallback mirroring the graph nodes */}
      <div className="mt-2.5 flex flex-wrap items-center gap-2">
        <label
          htmlFor="graph-highlight-select"
          className="text-[11px] font-medium text-[var(--dg-text-muted)]"
        >
          Highlight module:
        </label>
        <select
          id="graph-highlight-select"
          aria-label="Highlight module in dependency graph"
          value={selectedComponentId ?? ''}
          onChange={(event) => onSelectComponent(event.target.value || null)}
          className="h-7 rounded-[var(--dg-radius-md)] border border-[var(--dg-border-default)] bg-[var(--dg-bg-canvas)] px-2 font-mono text-[11px] text-[var(--dg-text-primary)]"
        >
          <option value="">All modules ({nodes.length})</option>
          {nodes.map((node) => (
            <option key={node.component.id} value={node.component.id}>
              {node.component.name} ({node.degree} edges)
            </option>
          ))}
        </select>
      </div>
    </Panel>
  );
}
