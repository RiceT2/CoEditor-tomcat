// Yjs WebSocket适配器（CRDT版本）
(function (global, factory) {
    typeof exports === 'object' && typeof module !== 'undefined' ? factory(exports, require('yjs')) :
        typeof define === 'function' && define.amd ? define(['exports', 'yjs'], factory) :
            (global = typeof globalThis !== 'undefined' ? globalThis : global || self, factory((global.Y = global.Y || {}, global.Y.WebSocketProvider = {}), global.Y));
}(this, (function (exports, Y) { 'use strict';

    class WebSocketProvider {
        constructor(url, room, doc) {
            this.url = url;
            this.room = room;
            this.doc = doc;
            this.awareness = new Awareness(doc);
            this.ws = null;
            this.status = 'disconnected';
            this.callbacks = new Map();
            this.ws = null;
            // 本地操作队列，用于处理网络延迟
            this.operationQueue = [];
            // 正在同步的操作ID
            this.syncingOpId = null;
            this.connect();

            // 监听文档变化并发送到服务器
            this.doc.on('update', (op) => {
                // 只发送本地生成的操作
                if (op.clientID === this.doc.clientID) {
                    this.operationQueue.push(op);
                    this.sendOperations();
                }
            });
        }

        // 发送队列中的操作
        sendOperations() {
            if (this.syncingOpId || this.operationQueue.length === 0 ||
                !this.ws || this.ws.readyState !== WebSocket.OPEN) {
                return;
            }

            const op = this.operationQueue[0];
            this.syncingOpId = `${op.clientID}-${op.version}`;

            this.ws.send(JSON.stringify({
                type: 'operation',
                op,
                room: this.room
            }));
        }

        // 处理服务器响应
        handleOperationAck(opId) {
            if (this.syncingOpId === opId && this.operationQueue.length > 0) {
                this.operationQueue.shift();
                this.syncingOpId = null;
                // 发送下一个操作
                this.sendOperations();
            }
        }

        connect() {
            if (this.ws) this.ws.close();
            this.status = 'connecting';
            this.emit('status', { status: this.status });

            this.ws = new WebSocket(this.url);
            this.ws.onopen = () => {
                this.status = 'connected';
                this.emit('status', { status: this.status });
                // 加入房间时请求完整历史
                this.ws.send(JSON.stringify({
                    type: 'join',
                    room: this.room
                }));
            };

            this.ws.onmessage = (event) => {
                const data = JSON.parse(event.data);

                if (data.type === 'operation') {
                    // 忽略自己发送的操作
                    if (data.op.clientID === this.doc.clientID) return;

                    const text = this.doc.getText('codemirror');
                    // 应用远程操作
                    if (text.applyRemoteOp(data.op)) {
                        // 确认收到操作
                        this.ws.send(JSON.stringify({
                            type: 'ack',
                            opId: `${data.op.clientID}-${data.op.version}`,
                            room: this.room
                        }));
                    }
                } else if (data.type === 'ack') {
                    this.handleOperationAck(data.opId);
                } else if (data.type === 'users') {
                    this.emit('status', {
                        status: this.status,
                        users: data.count
                    });
                } else if (data.type === 'sync') {
                    // 同步历史操作
                    const text = this.doc.getText('codemirror');
                    data.history.forEach(op => text.applyRemoteOp(op));
                }
            };

            this.ws.onclose = () => {
                this.status = 'disconnected';
                this.emit('status', { status: this.status });
                setTimeout(() => this.connect(), 3000); // 重连
            };
        }

        on(event, callback) {
            if (!this.callbacks.has(event)) this.callbacks.set(event, []);
            this.callbacks.get(event).push(callback);
        }

        emit(event, data) {
            this.callbacks.get(event)?.forEach(cb => cb(data));
        }
    }

    exports.WebSocketProvider = WebSocketProvider;
    Object.defineProperty(exports, '__esModule', { value: true });
})));