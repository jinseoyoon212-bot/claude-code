#pragma once

#include "CoreMinimal.h"
#include "GameFramework/Pawn.h"
#include "RacingCar.generated.h"

class UBoxComponent;
class UStaticMeshComponent;
class USpringArmComponent;
class UCameraComponent;
class UAudioComponent;
class UStaticMesh;
class UMaterialInterface;
class UEngineSoundWave;
class ARaceTrack;

/** Runtime state of one wheel. SI units (m, N, rad/s) unless noted. */
struct FCarWheel
{
	FVector LocalMount = FVector::ZeroVector; // cm, actor space
	bool bFront = false;
	bool bDriven = false;
	float Omega = 0.f;
	float Compression = 0.f;
	float RawCompression = 0.f;
	float PrevCompression = 0.f;
	float SuspensionLength = 0.f;
	bool bGrounded = false;
	FVector ContactPoint = FVector::ZeroVector; // cm, world
	FVector ContactNormal = FVector::UpVector;
	float SurfaceGrip = 1.f;
	float SurfaceDrag = 0.f;
	float Load = 0.f;
	float SlipRatio = 0.f;
	float SlipAngle = 0.f;
	float SpinAngle = 0.f;
};

/**
 * Rear-wheel-drive sports car with a custom raycast vehicle model:
 * spring/damper suspension + anti-roll bars, Pacejka "magic formula" tyres with friction ellipse,
 * wheel-spin integration, torque curve, 6-speed automatic gearbox, aero drag/downforce, ABS and TCS.
 */
UCLASS()
class REALRACER_API ARacingCar : public APawn
{
	GENERATED_BODY()

public:
	ARacingCar();

	virtual void Tick(float DeltaSeconds) override;

	// ---- Race bookkeeping (driven by ARacingGameMode) ----
	UPROPERTY() TObjectPtr<ARaceTrack> Track;
	bool bInputLocked = true;
	bool bAIDriver = false;
	float AISkill = 0.95f;
	float AILaneOffset = 0.f;
	FLinearColor BodyColor = FLinearColor(0.7f, 0.02f, 0.02f);
	FString DriverName = TEXT("Driver");

	int32 LapsDone = -1;
	float LastTrackDistance = 0.f;
	bool bPassedHalf = true;
	float LapStartTime = 0.f;
	float LastLapTime = 0.f;
	float BestLapTime = 0.f;
	bool bFinished = false;
	int32 FinishOrder = 0;
	float FinishTime = 0.f;
	float RaceProgress = 0.f;
	int32 RacePosition = 1;

	// ---- Queries for HUD ----
	float GetSpeedKmh() const { return FMath::Abs(ForwardSpeed) * 3.6f; }
	int32 GetGear() const { return CurrentGear; }
	float GetEngineRpm() const { return EngineRpm; }
	float GetRedlineRpm() const { return RedlineRpm; }
	bool IsTcsEnabled() const { return bTCS; }
	bool IsTcsActive() const { return bTcsActive; }
	bool IsAbsActive() const { return bAbsActive; }

	void PlaceCar(const FTransform& Transform);
	void ResetToTrack();
	void ToggleCamera();

protected:
	virtual void BeginPlay() override;

	// ---- Tuning ----
	UPROPERTY(EditAnywhere, Category = "Car|Body") float MassKg = 1450.f;
	UPROPERTY(EditAnywhere, Category = "Car|Body") float DragArea = 0.68f;   // Cd * A, m^2
	UPROPERTY(EditAnywhere, Category = "Car|Body") float LiftArea = 0.9f;    // Cl * A, m^2 (downforce)

	UPROPERTY(EditAnywhere, Category = "Car|Wheels") float WheelRadius = 0.34f;
	UPROPERTY(EditAnywhere, Category = "Car|Wheels") float WheelInertia = 1.6f;
	UPROPERTY(EditAnywhere, Category = "Car|Wheels") float TireGrip = 1.15f;
	UPROPERTY(EditAnywhere, Category = "Car|Wheels") float LatB = 10.f;
	UPROPERTY(EditAnywhere, Category = "Car|Wheels") float LatC = 1.9f;
	UPROPERTY(EditAnywhere, Category = "Car|Wheels") float LatE = 0.97f;
	UPROPERTY(EditAnywhere, Category = "Car|Wheels") float LongB = 12.f;
	UPROPERTY(EditAnywhere, Category = "Car|Wheels") float LongC = 1.65f;
	UPROPERTY(EditAnywhere, Category = "Car|Wheels") float LongE = 0.5f;
	UPROPERTY(EditAnywhere, Category = "Car|Wheels") float RollingResistance = 0.013f;

	UPROPERTY(EditAnywhere, Category = "Car|Suspension") float SuspensionRest = 0.32f;
	UPROPERTY(EditAnywhere, Category = "Car|Suspension") float SpringFront = 58000.f;
	UPROPERTY(EditAnywhere, Category = "Car|Suspension") float SpringRear = 52000.f;
	UPROPERTY(EditAnywhere, Category = "Car|Suspension") float DamperBump = 4200.f;
	UPROPERTY(EditAnywhere, Category = "Car|Suspension") float DamperRebound = 5200.f;
	UPROPERTY(EditAnywhere, Category = "Car|Suspension") float AntiRollFront = 26000.f;
	UPROPERTY(EditAnywhere, Category = "Car|Suspension") float AntiRollRear = 18000.f;
	UPROPERTY(EditAnywhere, Category = "Car|Suspension") float BumpStopStiffness = 300000.f;

	UPROPERTY(EditAnywhere, Category = "Car|Steering") float MaxSteerAngle = 34.f;
	UPROPERTY(EditAnywhere, Category = "Car|Steering") float HighSpeedSteerAngle = 7.f;
	UPROPERTY(EditAnywhere, Category = "Car|Steering") float SteerSpeed = 110.f;

	UPROPERTY(EditAnywhere, Category = "Car|Brakes") float BrakeTorqueFront = 3000.f;
	UPROPERTY(EditAnywhere, Category = "Car|Brakes") float BrakeTorqueRear = 1700.f;
	UPROPERTY(EditAnywhere, Category = "Car|Brakes") float HandbrakeTorque = 4000.f;
	UPROPERTY(EditAnywhere, Category = "Car|Brakes") bool bABS = true;
	UPROPERTY(EditAnywhere, Category = "Car|Brakes") float AbsSlipThreshold = 0.12f;

	UPROPERTY(EditAnywhere, Category = "Car|Engine") float IdleRpm = 900.f;
	UPROPERTY(EditAnywhere, Category = "Car|Engine") float RedlineRpm = 7600.f;
	UPROPERTY(EditAnywhere, Category = "Car|Engine") float UpshiftRpm = 7200.f;
	UPROPERTY(EditAnywhere, Category = "Car|Engine") float DownshiftRpm = 3400.f;
	UPROPERTY(EditAnywhere, Category = "Car|Engine") TArray<float> GearRatios;
	UPROPERTY(EditAnywhere, Category = "Car|Engine") float ReverseRatio = 3.3f;
	UPROPERTY(EditAnywhere, Category = "Car|Engine") float FinalDrive = 3.6f;
	UPROPERTY(EditAnywhere, Category = "Car|Engine") float DrivetrainEfficiency = 0.86f;
	UPROPERTY(EditAnywhere, Category = "Car|Engine") float ShiftTime = 0.18f;
	UPROPERTY(EditAnywhere, Category = "Car|Engine") bool bTCS = true;

private:
	UStaticMeshComponent* MakePart(const TCHAR* Name, UStaticMesh* Mesh, USceneComponent* Parent, const FVector& Location, const FVector& Scale, const FRotator& Rotation = FRotator::ZeroRotator);

	void GatherPlayerInput();
	void UpdateAI(float Dt);
	void UpdateGearSelection(float Dt);
	void UpdateSteering(float Dt);
	void UpdateGearbox(float Dt);
	void UpdateDrivetrain(float Dt);
	void SimulateWheels(float Dt);
	void ApplyAero();
	void UpdateVisuals(float Dt);
	void UpdateRecovery(float Dt);
	float EngineTorqueAt(float Rpm) const;
	float CurrentMaxSteer() const;

	UPROPERTY(VisibleAnywhere) TObjectPtr<UBoxComponent> Body;
	UPROPERTY(VisibleAnywhere) TObjectPtr<USpringArmComponent> SpringArm;
	UPROPERTY(VisibleAnywhere) TObjectPtr<UCameraComponent> ChaseCamera;
	UPROPERTY(VisibleAnywhere) TObjectPtr<UCameraComponent> HoodCamera;
	UPROPERTY(VisibleAnywhere) TObjectPtr<UAudioComponent> EngineAudio;
	UPROPERTY() TObjectPtr<UEngineSoundWave> EngineSound;
	UPROPERTY() TObjectPtr<UMaterialInterface> BaseMaterial;

	UPROPERTY() TArray<TObjectPtr<UStaticMeshComponent>> PaintParts;
	UPROPERTY() TArray<TObjectPtr<UStaticMeshComponent>> GlassParts;
	UPROPERTY() TArray<TObjectPtr<UStaticMeshComponent>> DarkParts;
	UPROPERTY() TArray<TObjectPtr<UStaticMeshComponent>> HeadLights;
	UPROPERTY() TArray<TObjectPtr<UStaticMeshComponent>> TailLights;
	UPROPERTY() TArray<TObjectPtr<UStaticMeshComponent>> TireParts;
	UPROPERTY() TArray<TObjectPtr<UStaticMeshComponent>> RimParts;

	TArray<FCarWheel> Wheels;

	// Driver inputs (0..1, steer -1..1)
	float RawThrottle = 0.f;
	float RawBrake = 0.f;
	float RawSteer = 0.f;
	bool bHandbrake = false;

	// Commands after reverse logic
	float ThrottleCmd = 0.f;
	float BrakeCmd = 0.f;

	float ForwardSpeed = 0.f; // m/s
	float SteerAngle = 0.f;   // deg
	int32 CurrentGear = 1;    // -1 = R, 1..N
	float ShiftTimer = 0.f;
	float ReverseHoldTimer = 0.f;
	float EngineRpm = 900.f;
	float WheelRpm = 0.f;
	float DriveTorquePerWheel = 0.f;
	float TcsFactor = 1.f;
	bool bTcsActive = false;
	bool bAbsActive = false;
	float SkidAmount = 0.f;
	float StuckTimer = 0.f;
	float FlipTimer = 0.f;
	bool bFirstPhysicsFrame = true;
	bool bHoodCam = false;
};
