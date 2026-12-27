"""Answers like Home Assistant, for the iPhone app's screens in the simulator: one lamp and a thermometer."""

import json
import sys
from http.server import BaseHTTPRequestHandler, HTTPServer

lamp = {"on": False}


class Home(BaseHTTPRequestHandler):
    def do_GET(self):
        states = [
            {"entity_id": "light.salon", "state": "on" if lamp["on"] else "off", "attributes": {"friendly_name": "Salon"}},
            {"entity_id": "sensor.dehors", "state": "4.2", "attributes": {"friendly_name": "Dehors", "unit_of_measurement": "°C"}},
        ]
        self.answer(states if self.path == "/api/states" else {"message": "API running."})

    def do_POST(self):
        self.rfile.read(int(self.headers.get("Content-Length", 0)))
        lamp["on"] = not lamp["on"]
        self.answer([])

    def answer(self, body):
        allowed = self.headers.get("Authorization") == "Bearer cle-de-test"
        data = json.dumps(body).encode()
        self.send_response(200 if allowed else 401)
        self.send_header("Content-Length", str(len(data)))
        self.end_headers()
        self.wfile.write(data)


HTTPServer(("0.0.0.0", int(sys.argv[1])), Home).serve_forever()
