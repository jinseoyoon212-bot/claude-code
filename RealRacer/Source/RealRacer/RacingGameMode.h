#pragma once

#include "CoreMinimal.h"
#include "GameFramework/GameModeBase.h"
#include "RacingGameMode.generated.h"

class ARaceTrack;
class ARacingCar;

enum class ERaceState : uint8
{
	Countdown,
	Racing,
	Finished
};

/** Builds the whole world at start (track, sky, sun, cars) and runs a 3-lap race vs AI. */
UCLASS()
class REALRACER_API ARacingGameMode : public AGameModeBase
{
	GENERATED_BODY()

public:
	ARacingGameMode();

	virtual void StartPlay() override;
	virtual void Tick(float DeltaSeconds) override;

	ERaceState GetRaceState() const { return State; }
	float GetStateTime() const { return StateTime; }
	float GetRaceTime() const;
	const TArray<TObjectPtr<ARacingCar>>& GetCars() const { return Cars; }

	void RestartRace();

	UPROPERTY(EditAnywhere, Category = "Race") int32 TotalLaps = 3;
	UPROPERTY(EditAnywhere, Category = "Race") int32 NumAICars = 5;

private:
	void SetupEnvironment();
	void SpawnCars();
	void UpdateProgress(ARacingCar* Car, float Now);
	void UpdatePositions();

	UPROPERTY() TObjectPtr<ARaceTrack> Track;
	UPROPERTY() TArray<TObjectPtr<ARacingCar>> Cars;
	UPROPERTY() TObjectPtr<ARacingCar> PlayerCar;

	ERaceState State = ERaceState::Countdown;
	float StateTime = 0.f;
	float RaceStartTime = 0.f;
	int32 FinishedCount = 0;
};
