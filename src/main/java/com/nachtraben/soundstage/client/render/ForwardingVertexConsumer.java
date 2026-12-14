package com.nachtraben.soundstage.client.render;

import com.mojang.blaze3d.vertex.VertexConsumer;

// Passes each vertex on, so a wrapper overrides only what it changes, and the methods a version adds are written once.
// A recorder has no delegate: it overrides every vertex method and drops what a bake does not keep.
abstract class ForwardingVertexConsumer implements VertexConsumer {
    final VertexConsumer delegate;

    ForwardingVertexConsumer(VertexConsumer delegate) {
        this.delegate = delegate;
    }

    //? if >=1.21.11 {
    /*@Override
    public VertexConsumer setColor(int argb) {
        return setColor(argb >> 16 & 255, argb >> 8 & 255, argb & 255, argb >>> 24);
    }

    @Override
    public VertexConsumer setLineWidth(float width) {
        if (delegate != null) delegate.setLineWidth(width);
        return this;
    }
    *///?}
    //? if >=26.3 {
    /*@Override
    public VertexConsumer setUv3(float u, float v) {
        if (delegate != null) delegate.setUv3(u, v);
        return this;
    }
    *///?}

    @Override
    public VertexConsumer addVertex(float x, float y, float z) {
        delegate.addVertex(x, y, z);
        return this;
    }

    @Override
    public VertexConsumer setColor(int red, int green, int blue, int alpha) {
        delegate.setColor(red, green, blue, alpha);
        return this;
    }

    @Override
    public VertexConsumer setUv(float u, float v) {
        delegate.setUv(u, v);
        return this;
    }

    @Override
    public VertexConsumer setUv1(int u, int v) {
        delegate.setUv1(u, v);
        return this;
    }

    @Override
    public VertexConsumer setUv2(int u, int v) {
        delegate.setUv2(u, v);
        return this;
    }

    @Override
    public VertexConsumer setNormal(float x, float y, float z) {
        delegate.setNormal(x, y, z);
        return this;
    }
}
