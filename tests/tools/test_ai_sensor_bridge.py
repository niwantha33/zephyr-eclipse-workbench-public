# SPDX-License-Identifier: Apache-2.0
import io
from pathlib import Path
import socket
import sys
import unittest

sys.path.insert(0,str(Path(__file__).resolve().parents[2]/"scripts"))
import ai_sensor_bridge as bridge


class SensorBridgeTests(unittest.TestCase):
    def test_real_loopback_and_console_filtering(self):
        with socket.socket(socket.AF_INET,socket.SOCK_DGRAM) as receiver:
            receiver.bind(("127.0.0.1",0))
            receiver.settimeout(1)
            port=receiver.getsockname()[1]
            source=io.BytesIO(b"boot\r\nZEWAI1,0,100,1,2\r\nZEWAI1,1,200,3,4\n")
            self.assertEqual(bridge.forward(source,port,2,2,2),2)
            self.assertEqual(receiver.recv(256),b"ZEWAI1,0,100,1,2")
            self.assertEqual(receiver.recv(256),b"ZEWAI1,1,200,3,4")

    def test_target_telemetry_frames_and_gap(self):
        with socket.socket(socket.AF_INET,socket.SOCK_DGRAM) as receiver:
            receiver.bind(("127.0.0.1",0))
            receiver.settimeout(1)
            port=receiver.getsockname()[1]
            frame=("ZEWAI-T1,"+"a"*64+",0,1000000,42,infer,5,5,1,-3,3").encode("ascii")
            source=io.BytesIO(b"boot\n"+frame+b"\n")
            self.assertEqual(bridge.forward_telemetry(source,port,1,2),1)
            self.assertEqual(receiver.recv(512),frame)
            wrong=frame.replace(b",0,1000000,",b",1,1000000,")
            with self.assertRaises(ValueError):
                bridge.forward_telemetry(io.BytesIO(wrong+b"\n"),port,1,2)

    def test_invalid_and_missing_frames(self):
        for raw in (b"ZEWAI1,1,0,1,2\n",b"ZEWAI1,0,0,128,1\n",
                    b"ZEWAI1,0,0,1\n",b"ZEWAI1,0,0,1,2",
                    b"AI_SENSOR_ERROR sample=0\n",b"",b"x"*257+b"\n"):
            with self.subTest(raw=raw),self.assertRaises(ValueError):
                bridge.forward(io.BytesIO(raw),49170,2,1,2)


if __name__=="__main__":
    unittest.main()
