// Yjs核心CRDT实现（简化版）
(function (global, factory) {
    typeof exports === 'object' && typeof module !== 'undefined' ? factory(exports) :
        typeof define === 'function' && define.amd ? define(['exports'], factory) :
            (global = typeof globalThis !== 'undefined' ? globalThis : global || self, factory(global.Y = {}));
}(this, (function (exports) { 'use strict';

    // 操作类型：插入/删除
    const INSERT = 1;
    const DELETE = 2;

    // 生成唯一ID（客户端ID + 时间戳 + 随机数）
    function generateId(clientId, clock) {
        return { client: clientId, clock: clock };
    }

    // 比较两个ID的大小（用于CRDT排序）
    function compareIds(a, b) {
        if (a.clock !== b.clock) return a.clock - b.clock;
        return a.client - b.client; // 客户端ID作为打破平局的依据
    }

    class YDoc {
        constructor() {
            this.clientID = Math.floor(Math.random() * 1000000); // 客户端唯一标识
            this.clock = 0; // 本地操作计数器
            this.texts = new Map(); // 存储文本类型数据
            this.callbacks = new Map(); // 事件回调
            this.history = new Map(); // 操作历史（用于冲突解决）
        }

        getText(name) {
            if (!this.texts.has(name)) {
                const text = new YText(this);
                this.texts.set(name, text);
            }
            return this.texts.get(name);
        }

        // 生成新操作ID
        createId() {
            const id = generateId(this.clientID, this.clock);
            this.clock++;
            return id;
        }

        // 处理远程操作
        applyUpdate(operations) {
            const text = this.getText('editor');
            operations.forEach(op => {
                if (op.type === INSERT) {
                    text.insert(op.positionId, op.content, op.id);
                } else if (op.type === DELETE) {
                    text.delete(op.id);
                }
            });
            this.emit('update', text);
        }

        on(event, callback) {
            if (!this.callbacks.has(event)) this.callbacks.set(event, []);
            this.callbacks.get(event).push(callback);
        }

        emit(event, ...args) {
            this.callbacks.get(event)?.forEach(cb => cb(...args));
        }
    }

// 更新的YText类
    class YText {
        constructor() {
            this.doc = null;
            this.content = '';
            this.observers = [];
            // 操作历史记录，用于冲突解决
            this.history = [];
            // 版本号，用于跟踪文档状态
            this.version = 0;
        }

        toString() {
            return this.content;
        }

        insert(position, text) {
            if (position < 0 || position > this.content.length) return;

            // 记录操作
            const op = {
                type: 'insert',
                position,
                text,
                version: this.version + 1,
                clientID: this.doc.clientID
            };

            this.content = this.content.substring(0, position) + text + this.content.substring(position);
            this.version++;
            this.history.push(op);
            this.notifyObservers(op);
            return op;
        }

        delete(position, length) {
            if (position < 0 || position + length > this.content.length) return;

            const deletedText = this.content.substring(position, position + length);
            // 记录操作
            const op = {
                type: 'delete',
                position,
                length,
                text: deletedText,
                version: this.version + 1,
                clientID: this.doc.clientID
            };

            this.content = this.content.substring(0, position) + this.content.substring(position + length);
            this.version++;
            this.history.push(op);
            this.notifyObservers(op);
            return op;
        }

        // 新增替换操作
        replace(position, length, newText) {
            if (position < 0 || position + length > this.content.length) return;

            const deletedText = this.content.substring(position, position + length);
            // 记录操作
            const op = {
                type: 'replace',
                position,
                length,
                oldText: deletedText,
                newText,
                version: this.version + 1,
                clientID: this.doc.clientID
            };

            this.content = this.content.substring(0, position) + newText + this.content.substring(position + length);
            this.version++;
            this.history.push(op);
            this.notifyObservers(op);
            return op;
        }

        // 应用远程操作
        applyRemoteOp(op) {
            if (op.version <= this.version) return false;

            switch (op.type) {
                case 'insert':
                    this.content = this.content.substring(0, op.position) + op.text + this.content.substring(op.position);
                    break;
                case 'delete':
                    this.content = this.content.substring(0, op.position) + this.content.substring(op.position + op.length);
                    break;
                case 'replace':
                    this.content = this.content.substring(0, op.position) + op.newText + this.content.substring(op.position + op.length);
                    break;
            }

            this.version = op.version;
            this.history.push(op);
            this.notifyObservers(op);
            return true;
        }

        observe(observer) {
            this.observers.push(observer);
        }

        notifyObservers(op) {
            this.observers.forEach(observer => observer(op));
            if (this.doc) {
                this.doc.emit('update', op);
            }
        }

        get length() {
            return this.content.length;
        }
    }

    exports.Doc = YDoc;
    exports.Text = YText;
    Object.defineProperty(exports, '__esModule', { value: true });
})));