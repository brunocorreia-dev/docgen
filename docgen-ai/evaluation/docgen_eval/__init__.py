"""Evaluates DocGen with real models (plan: docs/implementation/b8-evaluation-plan.md, D-50).

The evaluator treats the product as something it does not control: it runs the same commands a
person would, watches what reaches the model, and judges the files that are left. Nothing here is
part of the distributed package, and nothing here changes how DocGen behaves.
"""
