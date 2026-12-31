package mod.azure.ovomorphosis.client.facehugger;

import mod.azure.azurelib.animation.pose.AzBoneChain;
import mod.azure.azurelib.animation.pose.AzPoseContext;
import mod.azure.azurelib.animation.pose.AzPoseModifier;
import mod.azure.azurelib.animation.pose.AzVectors;
import mod.azure.azurelib.util.math.Vector3f;

import mod.azure.ovomorphosis.entities.facehugger.FacehuggerEntity;

public final class HeadWrapModifier implements AzPoseModifier<FacehuggerEntity> {

    private static final float PIXEL = 1.0F / 16.0F;

    private static final float GRIP_RATE = 0.35F;

    private final boolean tail;

    private final float tipX;

    private final float tipZ;

    private final String[] bones;

    private HeadWrapModifier(boolean tail, float tipX, float tipZ, String... bones) {
        this.tail = tail;
        this.tipX = tipX;
        this.tipZ = tipZ;
        this.bones = bones;
    }

    public static HeadWrapModifier leg(String finger, float tip) {
        return new HeadWrapModifier(false, tip, 0.0F, finger + "Base", finger, finger + "Middle", finger + "End");
    }

    public static HeadWrapModifier tail(float tip, String... bones) {
        return new HeadWrapModifier(true, 0.0F, tip, bones);
    }

    @Override
    public void apply(AzPoseContext<FacehuggerEntity> pose) {
        State state = pose.state(State::new);
        HeadWrap.Placement placement = FacehuggerModelRenderer.findPlacement(pose.animatable());

        if (placement == null) {
            state.grip = 0.0F;
            return;
        }

        if (state.chain == null) {
            if (state.failed) {
                return;
            }

            state.chain = AzBoneChain.resolve(pose, bones);

            if (state.chain == null) {
                state.failed = true;
                return;
            }
        }

        state.grip += (1.0F - state.grip) * (1.0F - (float) Math.exp(-GRIP_RATE * pose.deltaTicks()));
        wrap(state, placement.box());
    }

    private void wrap(State state, HeadBox box) {
        AzBoneChain chain = state.chain;
        Vector3f joint = state.joint;
        Vector3f next = state.next;
        chain.reset();
        chainPoint(chain, 0, joint).mul(1.0F / PIXEL);

        if (tail) {
            box.tailPath(state.path, joint.x, joint.y, joint.z);
        } else {
            chainPoint(chain, 2, next).mul(1.0F / PIXEL);
            box.legPath(state.path, joint.x, joint.y, joint.z, next.x - joint.x, next.y - joint.y);
        }

        for (int i = 0; i < chain.size(); i++) {
            chainPoint(chain, i, state.start);
            chainPoint(chain, i + 1, state.end);
            float length = AzVectors.distance(state.end, state.start) / PIXEL;
            state.path.advance(joint, length, next);
            state.target.load(next);
            state.target.sub(joint);
            state.target.mul(PIXEL);
            state.target.add(state.start);
            chain.aim(i, state.end, state.target, state.grip);
            joint.load(next);
        }

        chain.apply();
    }

    private Vector3f chainPoint(AzBoneChain chain, int index, Vector3f dest) {
        return index < chain.size()
            ? chain.joint(index, dest)
            : chain.pointOnBone(chain.size() - 1, tipX, 0.0F, tipZ, dest);
    }

    private static final class State {

        private final HeadPath path = new HeadPath();

        private final Vector3f joint = new Vector3f();

        private final Vector3f next = new Vector3f();

        private final Vector3f start = new Vector3f();

        private final Vector3f end = new Vector3f();

        private final Vector3f target = new Vector3f();

        private AzBoneChain chain;

        private float grip;

        private boolean failed;
    }
}
