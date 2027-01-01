export interface DevDemoLaunchSpec {
  command: string;
  args: string[];
  cwd: string;
  env: NodeJS.ProcessEnv;
}

export function buildDevDemoLaunchSpec(
  extraArgs?: readonly string[],
  baseEnv?: NodeJS.ProcessEnv,
  execPath?: string,
): DevDemoLaunchSpec;
