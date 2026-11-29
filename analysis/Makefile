VENV := .venv
.DEFAULT_GOAL := venv
PYTHON := $(VENV)/bin/python
PIP := $(VENV)/bin/pip
PYTEST := $(VENV)/bin/pytest

.PHONY: venv test reproduce report clean

$(VENV)/bin/python:
	python3 -m venv $(VENV)

$(VENV)/.requirements-installed: requirements.txt $(VENV)/bin/python
	$(PIP) install -r requirements.txt
	touch $@

venv: $(VENV)/.requirements-installed

reproduce: venv
	bash scripts/run-all.sh "$(abspath $(PYTHON))"

report:
	python3 scripts/report_alibaba_results.py

test: venv
	$(PYTEST) -q

clean:
	rm -rf $(VENV) .pytest_cache src/recon/__pycache__ tests/__pycache__
