"""Model download through the provider, with progress (EP04-T04).

Only the Java application starts it, after the user confirmed the download.
"""

from docgen_ai.contract import ModelPullRequest, ModelPullResult, Provenance
from docgen_ai.pipelines.runner import Emitter
from docgen_ai.providers.base import ModelProvider, ProviderError


async def run(
    request: ModelPullRequest, provider: ModelProvider, emitter: Emitter
) -> tuple[ModelPullResult, Provenance]:
    last_status = ""
    async for progress in provider.pull_model(request.name):
        last_status = progress.status
        percent = None
        if progress.total and progress.completed is not None:
            percent = round(progress.completed * 100 / progress.total, 1)
        emitter.progress(progress.status, percent)
    if last_status != "success":
        raise ProviderError("the download ended without success")
    provenance = Provenance(
        provider=provider.name,
        model=request.name,
        prompt_version="none",
        result_schema_version="1",
    )
    return ModelPullResult(name=request.name), provenance
