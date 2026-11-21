"""
Lightweight UDP broadcast auto-discovery responder for the AFTERNET Local Emergency Gateway.
Allows Android phones on the same isolated local Wi-Fi or personal hotspot to discover the
gateway's LAN URL with one tap instead of typing IPv4 addresses manually.
"""

from __future__ import annotations

import json
import logging
import socket
import threading
from typing import Optional

logger = logging.getLogger("afternet.gateway.discovery")

DISCOVERY_REQUEST_PREFIX = "AFTERNET_DISCOVER_V1"


class GatewayDiscoveryResponder:
    """Listens on UDP [udp_port] and replies to local AFTERNET discovery probes."""

    def __init__(
        self,
        gateway_id: str,
        http_port: int = 8765,
        station_name: str = "AFTERNET Local Station",
        udp_port: int = 8766,
    ) -> None:
        self.gateway_id = gateway_id
        self.http_port = http_port
        self.station_name = station_name
        self.udp_port = udp_port
        self._stop_event = threading.Event()
        self._thread: Optional[threading.Thread] = None
        self._sock: Optional[socket.socket] = None

    def start(self) -> None:
        if self._thread is not None and self._thread.is_alive():
            return
        try:
            sock = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
            sock.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
            sock.setsockopt(socket.SOL_SOCKET, socket.SO_BROADCAST, 1)
            sock.settimeout(0.5)
            sock.bind(("0.0.0.0", self.udp_port))
            self._sock = sock
        except OSError as exc:
            logger.warning("UDP discovery disabled on port %d: %s", self.udp_port, exc)
            return

        self._stop_event.clear()
        self._thread = threading.Thread(target=self._serve, name="afternet-udp-discovery", daemon=True)
        self._thread.start()
        logger.info("UDP gateway discovery listening on 0.0.0.0:%d", self.udp_port)

    def stop(self) -> None:
        self._stop_event.set()
        if self._sock is not None:
            try:
                self._sock.close()
            except OSError:
                pass
            self._sock = None
        if self._thread is not None:
            self._thread.join(timeout=1.5)
            self._thread = None

    def _serve(self) -> None:
        assert self._sock is not None
        payload = json.dumps(
            {
                "type": "AFTERNET_GATEWAY",
                "gatewayId": self.gateway_id,
                "port": self.http_port,
                "stationName": self.station_name,
                "protocolVersion": 1,
            },
            separators=(",", ":"),
        ).encode("utf-8")

        while not self._stop_event.is_set():
            try:
                data, addr = self._sock.recvfrom(512)
            except socket.timeout:
                continue
            except OSError:
                break
            text = data.decode("utf-8", errors="ignore").strip()
            if text.startswith(DISCOVERY_REQUEST_PREFIX):
                try:
                    self._sock.sendto(payload, addr)
                except OSError:
                    continue
