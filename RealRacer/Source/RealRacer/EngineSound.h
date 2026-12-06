#pragma once

#include "CoreMinimal.h"
#include "Sound/SoundWaveProcedural.h"
#include <atomic>
#include "EngineSound.generated.h"

/**
 * Real-time synthesized V8 engine + tyre squeal.
 * The game thread only pushes RPM / throttle / skid; samples are generated on the audio thread.
 */
UCLASS()
class REALRACER_API UEngineSoundWave : public USoundWaveProcedural
{
	GENERATED_BODY()

public:
	UEngineSoundWave(const FObjectInitializer& ObjectInitializer);

	virtual int32 OnGeneratePCMAudio(TArray<uint8>& OutAudio, int32 NumSamples) override;

	void SetParams(float InRpm, float InThrottle, float InSkid)
	{
		TargetRpm.store(InRpm, std::memory_order_relaxed);
		TargetThrottle.store(InThrottle, std::memory_order_relaxed);
		TargetSkid.store(InSkid, std::memory_order_relaxed);
	}

private:
	static constexpr int32 SampleRateHz = 44100;

	std::atomic<float> TargetRpm{ 900.f };
	std::atomic<float> TargetThrottle{ 0.f };
	std::atomic<float> TargetSkid{ 0.f };

	// Audio-thread-only state
	float Rpm = 900.f;
	float Throttle = 0.f;
	float Skid = 0.f;
	float Phase = 0.f;
	float SubPhase = 0.f;
	float SquealPhase = 0.f;
	float WobblePhase = 0.f;
	float LowPass = 0.f;
	float NoiseLowPass = 0.f;
	uint32 NoiseState = 0x12345678u;
};
