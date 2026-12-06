#include "RacingGameMode.h"
#include "RaceTrack.h"
#include "RacingCar.h"
#include "RacingHUD.h"
#include "RacingPlayerController.h"
#include "Engine/World.h"
#include "Engine/DirectionalLight.h"
#include "Engine/SkyLight.h"
#include "Engine/ExponentialHeightFog.h"
#include "Engine/PostProcessVolume.h"
#include "Components/DirectionalLightComponent.h"
#include "Components/SkyLightComponent.h"
#include "Components/SkyAtmosphereComponent.h"
#include "Components/ExponentialHeightFogComponent.h"
#include "GameFramework/PlayerController.h"
#include "InputCoreTypes.h"

ARacingGameMode::ARacingGameMode()
{
	PrimaryActorTick.bCanEverTick = true;
	DefaultPawnClass = nullptr; // cars are spawned and possessed manually
	HUDClass = ARacingHUD::StaticClass();
	PlayerControllerClass = ARacingPlayerController::StaticClass();
}

void ARacingGameMode::StartPlay()
{
	SetupEnvironment();

	FActorSpawnParameters Params;
	Params.SpawnCollisionHandlingOverride = ESpawnActorCollisionHandlingMethod::AlwaysSpawn;
	Track = GetWorld()->SpawnActor<ARaceTrack>(ARaceTrack::StaticClass(), FTransform::Identity, Params);
	Track->BuildTrack();

	SpawnCars();

	Super::StartPlay();

	RestartRace();
}

void ARacingGameMode::SetupEnvironment()
{
	UWorld* World = GetWorld();
	const bool bMobile = (PLATFORM_ANDROID || PLATFORM_IOS);
	constexpr ESpawnActorCollisionHandlingMethod Always = ESpawnActorCollisionHandlingMethod::AlwaysSpawn;

	// Sun
	const FTransform SunTransform(FRotator(-38.f, 35.f, 0.f), FVector(0, 0, 2000));
	if (ADirectionalLight* Sun = World->SpawnActorDeferred<ADirectionalLight>(ADirectionalLight::StaticClass(), SunTransform, nullptr, nullptr, Always))
	{
		if (UDirectionalLightComponent* Light = Cast<UDirectionalLightComponent>(Sun->GetLightComponent()))
		{
			Light->SetMobility(EComponentMobility::Movable);
			Light->Intensity = 8.f;
			Light->SetAtmosphereSunLight(true);
			Light->DynamicShadowDistanceMovableLight = bMobile ? 8000.f : 30000.f;
			Light->DynamicShadowCascades = bMobile ? 2 : 4;
			Light->LightSourceAngle = 0.5f;
		}
		Sun->FinishSpawning(SunTransform);
	}

	// Physically based sky
	FActorSpawnParameters Params;
	Params.SpawnCollisionHandlingOverride = Always;
	World->SpawnActor<ASkyAtmosphere>(ASkyAtmosphere::StaticClass(), FTransform::Identity, Params);

	if (ASkyLight* Sky = World->SpawnActorDeferred<ASkyLight>(ASkyLight::StaticClass(), FTransform::Identity, nullptr, nullptr, Always))
	{
		if (USkyLightComponent* SkyComp = Sky->GetLightComponent())
		{
			SkyComp->SetMobility(EComponentMobility::Movable);
			SkyComp->bRealTimeCapture = true;
			SkyComp->SourceType = ESkyLightSourceType::SLS_CapturedScene;
		}
		Sky->FinishSpawning(FTransform::Identity);
		if (USkyLightComponent* SkyComp = Sky->GetLightComponent()) { SkyComp->RecaptureSky(); }
	}

	if (AExponentialHeightFog* Fog = World->SpawnActor<AExponentialHeightFog>(AExponentialHeightFog::StaticClass(), FTransform::Identity, Params))
	{
		Fog->GetComponent()->SetFogDensity(0.006f);
		Fog->GetComponent()->SetFogHeightFalloff(0.15f);
	}

	if (APostProcessVolume* PP = World->SpawnActor<APostProcessVolume>(APostProcessVolume::StaticClass(), FTransform::Identity, Params))
	{
		PP->bUnbound = true;
		PP->Settings.bOverride_MotionBlurAmount = true;
		PP->Settings.MotionBlurAmount = bMobile ? 0.f : 0.35f;
		PP->Settings.bOverride_BloomIntensity = true;
		PP->Settings.BloomIntensity = 0.6f;
		PP->Settings.bOverride_VignetteIntensity = true;
		PP->Settings.VignetteIntensity = 0.3f;
	}
}

void ARacingGameMode::SpawnCars()
{
	UWorld* World = GetWorld();
	FActorSpawnParameters Params;
	Params.SpawnCollisionHandlingOverride = ESpawnActorCollisionHandlingMethod::AlwaysSpawn;

	static const FLinearColor Colors[] =
	{
		FLinearColor(0.02f, 0.1f, 0.6f), FLinearColor(0.8f, 0.45f, 0.02f), FLinearColor(0.05f, 0.4f, 0.08f),
		FLinearColor(0.7f, 0.7f, 0.72f), FLinearColor(0.02f, 0.02f, 0.02f), FLinearColor(0.4f, 0.05f, 0.5f),
		FLinearColor(0.75f, 0.65f, 0.02f)
	};
	static const TCHAR* Names[] = { TEXT("M. Rossi"), TEXT("K. Tanaka"), TEXT("L. Weber"), TEXT("J. Park"), TEXT("A. Silva"), TEXT("E. Novak"), TEXT("T. Becker") };

	const int32 Total = FMath::Clamp(NumAICars, 0, 7) + 1;
	const int32 PlayerSlot = Total - 1; // player starts at the back of the grid
	for (int32 i = 0; i < Total; ++i)
	{
		ARacingCar* Car = World->SpawnActor<ARacingCar>(ARacingCar::StaticClass(), Track->GetGridTransform(i), Params);
		if (!Car) { continue; }
		Car->Track = Track;
		if (i == PlayerSlot)
		{
			Car->DriverName = TEXT("YOU");
			Car->BodyColor = FLinearColor(0.75f, 0.02f, 0.02f);
			PlayerCar = Car;
		}
		else
		{
			Car->bAIDriver = true;
			Car->AISkill = 0.97f - 0.02f * i;
			Car->AILaneOffset = (i % 2 == 0 ? -1.f : 1.f) * 120.f;
			Car->BodyColor = Colors[i % UE_ARRAY_COUNT(Colors)];
			Car->DriverName = Names[i % UE_ARRAY_COUNT(Names)];
		}
		Cars.Add(Car);
	}

	if (APlayerController* PC = World->GetFirstPlayerController())
	{
		if (PlayerCar) { PC->Possess(PlayerCar); }
	}
}

void ARacingGameMode::RestartRace()
{
	const float Now = GetWorld()->GetTimeSeconds();
	for (int32 i = 0; i < Cars.Num(); ++i)
	{
		ARacingCar* Car = Cars[i];
		if (!Car) { continue; }
		Car->PlaceCar(Track->GetGridTransform(i));
		Car->bInputLocked = true;
		Car->LapsDone = -1;
		Car->LastTrackDistance = Track->GetDistanceAtLocation(Car->GetActorLocation());
		Car->bPassedHalf = true;
		Car->LapStartTime = Now;
		Car->LastLapTime = 0.f;
		Car->BestLapTime = 0.f;
		Car->bFinished = false;
		Car->FinishOrder = 0;
		Car->FinishTime = 0.f;
	}
	FinishedCount = 0;
	State = ERaceState::Countdown;
	StateTime = 0.f;
	RaceStartTime = Now;
}

float ARacingGameMode::GetRaceTime() const
{
	if (State == ERaceState::Countdown) { return 0.f; }
	return GetWorld()->GetTimeSeconds() - RaceStartTime;
}

void ARacingGameMode::Tick(float DeltaSeconds)
{
	Super::Tick(DeltaSeconds);
	if (!Track) { return; }

	const float Now = GetWorld()->GetTimeSeconds();
	StateTime += DeltaSeconds;

	if (State == ERaceState::Countdown && StateTime >= 3.f)
	{
		State = ERaceState::Racing;
		StateTime = 0.f;
		RaceStartTime = Now;
		for (ARacingCar* Car : Cars)
		{
			if (Car) { Car->bInputLocked = false; Car->LapStartTime = Now; }
		}
	}

	if (State != ERaceState::Countdown)
	{
		for (ARacingCar* Car : Cars)
		{
			if (Car) { UpdateProgress(Car, Now); }
		}
	}
	UpdatePositions();

	if (State == ERaceState::Racing && PlayerCar && PlayerCar->bFinished)
	{
		State = ERaceState::Finished;
		StateTime = 0.f;
	}

	if (State == ERaceState::Finished && StateTime > 1.f)
	{
		if (APlayerController* PC = GetWorld()->GetFirstPlayerController())
		{
			const ARacingHUD* HUD = PC->GetHUD<ARacingHUD>();
			if (PC->WasInputKeyJustPressed(EKeys::Enter) || PC->WasInputKeyJustPressed(EKeys::Gamepad_Special_Right) ||
				(HUD && HUD->WasButtonPressed(ETouchButton::Restart)))
			{
				RestartRace();
			}
		}
	}
}

void ARacingGameMode::UpdateProgress(ARacingCar* Car, float Now)
{
	const float L = Track->GetLength();
	const float D = Track->GetDistanceAtLocation(Car->GetActorLocation());

	if (D > 0.4f * L && D < 0.6f * L) { Car->bPassedHalf = true; }

	if (Car->LastTrackDistance > 0.75f * L && D < 0.25f * L && Car->bPassedHalf)
	{
		// Crossed the line going forwards
		++Car->LapsDone;
		Car->bPassedHalf = false;
		if (Car->LapsDone >= 1)
		{
			const float LapTime = Now - Car->LapStartTime;
			Car->LastLapTime = LapTime;
			if (Car->BestLapTime <= 0.f || LapTime < Car->BestLapTime) { Car->BestLapTime = LapTime; }
		}
		Car->LapStartTime = Now;
		if (Car->LapsDone >= TotalLaps && !Car->bFinished)
		{
			Car->bFinished = true;
			Car->FinishOrder = ++FinishedCount;
			Car->FinishTime = Now - RaceStartTime;
		}
	}
	else if (Car->LastTrackDistance < 0.25f * L && D > 0.75f * L && !Car->bPassedHalf)
	{
		// Reversed back over the line
		--Car->LapsDone;
		Car->bPassedHalf = true;
	}

	Car->LastTrackDistance = D;
	Car->RaceProgress = Car->LapsDone * L + D;
}

void ARacingGameMode::UpdatePositions()
{
	TArray<ARacingCar*> Sorted;
	for (ARacingCar* Car : Cars) { if (Car) { Sorted.Add(Car); } }
	Sorted.Sort([](const ARacingCar& A, const ARacingCar& B)
	{
		if (A.bFinished != B.bFinished) { return A.bFinished; }
		if (A.bFinished) { return A.FinishOrder < B.FinishOrder; }
		return A.RaceProgress > B.RaceProgress;
	});
	for (int32 i = 0; i < Sorted.Num(); ++i) { Sorted[i]->RacePosition = i + 1; }
}
