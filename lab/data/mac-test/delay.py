#!/usr/bin/env python3
"""python3 -I delay.py <ms each way> : 127.0.0.1:25566 is the server on 127.0.0.1:25565, but further away. Stop it with Ctrl+C or kill"""
import asyncio, socket, sys
ms = float(sys.argv[1]); LISTEN = int(sys.argv[2]) if len(sys.argv) > 2 else 25566; SERVER = int(sys.argv[3]) if len(sys.argv) > 3 else 25565
async def one_way(reader, writer):
    loop, queue = asyncio.get_running_loop(), asyncio.Queue()
    async def read():
        data = b'x'
        while data:
            try: data = await reader.read(65536)
            except OSError: data = b''
            queue.put_nowait((loop.time() + ms / 1000, data))
    task = asyncio.create_task(read())
    try:
        while True:
            when, data = await queue.get()
            await asyncio.sleep(max(0, when - loop.time()))
            if not data: break
            writer.write(data); await writer.drain()
    except OSError: pass
    task.cancel(); writer.close()
async def join(reader, writer):
    try: r, w = await asyncio.open_connection('127.0.0.1', SERVER)
    except OSError as e: print(e); writer.close(); return
    for x in (writer, w): x.get_extra_info('socket').setsockopt(socket.IPPROTO_TCP, socket.TCP_NODELAY, 1)
    await asyncio.gather(one_way(reader, w), one_way(r, writer))
async def main():
    async with await asyncio.start_server(join, '127.0.0.1', LISTEN) as server:
        print('ready', flush=True); await server.serve_forever()
try: asyncio.run(main())
except KeyboardInterrupt: pass
