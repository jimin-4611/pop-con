import React from 'react';
import { Composition } from 'remotion';
import { Ad, AD_FRAMES } from './ad/Ad';
import { Demo, DEMO_FRAMES } from './demo/Demo';
import { Smart, SMART_FRAMES } from './smart/Smart';
import { FPS, W, H } from './theme';

export const Root: React.FC = () => (
  <>
    <Composition id="Ad" component={Ad} durationInFrames={AD_FRAMES} fps={FPS} width={W} height={H} />
    <Composition id="Demo" component={Demo} durationInFrames={DEMO_FRAMES} fps={FPS} width={W} height={H} />
    <Composition id="Smart" component={Smart} durationInFrames={SMART_FRAMES} fps={FPS} width={W} height={H} />
  </>
);
