#include "EngineSound.h"

UEngineSoundWave::UEngineSoundWave(const FObjectInitializer& ObjectInitializer)
	: Super(ObjectInitializer)
{
	SetSampleRate(SampleRateHz);
	NumChannels = 1;
	Duration = INDEFINITELY_LOOPING_DURATION;
	bLooping = false;
}

int32 UEngineSoundWave::OnGeneratePCMAudio(TArray<uint8>& OutAudio, int32 NumSamples)
{
	OutAudio.Reset();
	OutAudio.AddUninitialized(NumSamples * sizeof(int16));
	int16* Out = reinterpret_cast<int16*>(OutAudio.GetData());

	const float TRpm = TargetRpm.load(std::memory_order_relaxed);
	const float TThrottle = TargetThrottle.load(std::memory_order_relaxed);
	const float TSkid = TargetSkid.load(std::memory_order_relaxed);
	const float Inv = 1.f / SampleRateHz;

	for (int32 i = 0; i < NumSamples; ++i)
	{
		Rpm += (TRpm - Rpm) * 0.0015f;
		Throttle += (TThrottle - Throttle) * 0.001f;
		Skid += (TSkid - Skid) * 0.0008f;

		// 4-stroke V8: 4 firing pulses per crank revolution
		const float FireHz = Rpm / 60.f * 4.f;
		Phase += FireHz * Inv;
		if (Phase >= 1.f) { Phase -= 1.f; }
		SubPhase += FireHz * 0.5f * Inv;
		if (SubPhase >= 1.f) { SubPhase -= 1.f; }

		// white noise (xorshift)
		NoiseState ^= NoiseState << 13;
		NoiseState ^= NoiseState >> 17;
		NoiseState ^= NoiseState << 5;
		const float Noise = (NoiseState & 0xFFFF) / 32767.5f - 1.f;
		NoiseLowPass += (Noise - NoiseLowPass) * 0.25f;

		const float TwoPi = 2.f * UE_PI;
		const float Pulse = FMath::Exp(-Phase * 7.f) * 2.f - 0.3f;
		const float Tone = 0.45f * FMath::Sin(TwoPi * Phase)
			+ 0.25f * FMath::Sin(2.f * TwoPi * Phase + 0.5f)
			+ 0.22f * FMath::Sin(TwoPi * SubPhase); // lumpy V8 burble
		const float Intake = NoiseLowPass * (0.15f + 0.6f * Throttle) * (0.5f + 0.5f * Pulse);

		const float Amp = 0.25f + 0.55f * Throttle;
		const float Raw = (Tone * 0.65f + Pulse * 0.35f) * Amp + Intake * 0.3f;
		LowPass += (Raw - LowPass) * (0.12f + 0.45f * Throttle);

		// tyre squeal
		WobblePhase += 7.f * Inv;
		if (WobblePhase >= 1.f) { WobblePhase -= 1.f; }
		SquealPhase += (1150.f + 120.f * FMath::Sin(TwoPi * WobblePhase)) * Inv;
		if (SquealPhase >= 1.f) { SquealPhase -= 1.f; }
		const float Squeal = (FMath::Sin(TwoPi * SquealPhase) * 0.22f + Noise * 0.06f) * Skid;

		const float Sample = FMath::Clamp(LowPass * 0.8f + Squeal, -1.f, 1.f);
		Out[i] = static_cast<int16>(Sample * 32767.f * 0.7f);
	}
	return NumSamples;
}
