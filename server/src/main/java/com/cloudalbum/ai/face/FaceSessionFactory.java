package com.cloudalbum.ai.face;

import ai.onnxruntime.OrtEnvironment;
import ai.onnxruntime.OrtSession;

/** 会话工厂：便于测试注入假实现，验证重载成功/失败/超时。 */
public interface FaceSessionFactory {

    Sessions create(ModelRegistry registry) throws Exception;

    record Sessions(OrtEnvironment env, OrtSession detect, OrtSession embed) {

        public void close() {
            closeQuietly(detect);
            closeQuietly(embed);
        }

        private static void closeQuietly(OrtSession session) {
            if (session == null) {
                return;
            }
            try {
                session.close();
            } catch (Exception ignored) {
                // ignore
            }
        }
    }
}

/** 默认实现：CPU、单会话、线程数与现状一致。 */
class OrtSessionFactory implements FaceSessionFactory {

    @Override
    public Sessions create(ModelRegistry registry) throws Exception {
        OrtEnvironment env = OrtEnvironment.getEnvironment();
        OrtSession.SessionOptions options = new OrtSession.SessionOptions();
        options.setIntraOpNumThreads(Math.max(1, Math.min(4, Runtime.getRuntime().availableProcessors())));
        OrtSession detect = env.createSession(registry.detectModel().toString(), options);
        OrtSession embed = env.createSession(registry.embedModel().toString(), options);
        return new Sessions(env, detect, embed);
    }
}