IMAGE ?= angband/orca:dev

.PHONY: image smoke trust

# The image, for this machine's architecture (CI builds amd64 and arm64 on native runners).
image:
	docker build -t $(IMAGE) image

# The smoke tests, as Angband runs agents: no network, a read-only root, a fresh HOME, user 10001.
smoke:
	docker run --rm --network none --read-only --tmpfs /tmp --tmpfs /workspace:uid=10001,gid=10001 \
	  -e HOME=/workspace/home -v "$(CURDIR)/image/smoke.sh:/smoke.sh:ro" $(IMAGE) sh /smoke.sh

# The native launchers (scala-cli, cs) take their trust store from JAVA_TOOL_OPTIONS. Needs the network; downloads
# nothing.
trust:
	docker run --rm --read-only --tmpfs /tmp --tmpfs /workspace:uid=10001,gid=10001 \
	  -e HOME=/workspace/home -v "$(CURDIR)/image/trust.sh:/trust.sh:ro" $(IMAGE) sh /trust.sh
