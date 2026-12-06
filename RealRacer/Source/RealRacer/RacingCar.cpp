#include "RacingCar.h"
#include "RaceTrack.h"
#include "RacingHUD.h"
#include "EngineSound.h"
#include "Components/BoxComponent.h"
#include "Components/StaticMeshComponent.h"
#include "Components/AudioComponent.h"
#include "GameFramework/SpringArmComponent.h"
#include "GameFramework/PlayerController.h"
#include "Camera/CameraComponent.h"
#include "Engine/StaticMesh.h"
#include "Engine/World.h"
#include "Engine/CollisionProfile.h"
#include "Materials/MaterialInstanceDynamic.h"
#include "UObject/ConstructorHelpers.h"
#include "InputCoreTypes.h"

namespace
{
	constexpr float Gravity = 9.81f;
	constexpr float AirDensity = 1.225f;

	/** Pacejka magic formula, normalised so the peak is 1. */
	float MagicFormula(float X, float B, float C, float E)
	{
		const float BX = B * X;
		return FMath::Sin(C * FMath::Atan(BX - E * (BX - FMath::Atan(BX))));
	}

	void ApplyBrakeTorque(float& Omega, float BrakeTorque, float Dt, float Inertia)
	{
		const float Delta = BrakeTorque / Inertia * Dt;
		if (FMath::Abs(Omega) <= Delta) { Omega = 0.f; }
		else { Omega -= FMath::Sign(Omega) * Delta; }
	}

	float HeadingOf(const FVector& Dir)
	{
		return FMath::Atan2(Dir.Y, Dir.X);
	}
}

ARacingCar::ARacingCar()
{
	PrimaryActorTick.bCanEverTick = true;
	PrimaryActorTick.TickGroup = TG_PrePhysics;
	AutoPossessAI = EAutoPossessAI::Disabled;

	GearRatios = { 3.25f, 2.2f, 1.65f, 1.3f, 1.06f, 0.87f };

	static ConstructorHelpers::FObjectFinder<UStaticMesh> CubeFinder(TEXT("/Engine/BasicShapes/Cube.Cube"));
	static ConstructorHelpers::FObjectFinder<UStaticMesh> CylinderFinder(TEXT("/Engine/BasicShapes/Cylinder.Cylinder"));
	static ConstructorHelpers::FObjectFinder<UMaterialInterface> MatFinder(TEXT("/Engine/BasicShapes/BasicShapeMaterial.BasicShapeMaterial"));
	UStaticMesh* Cube = CubeFinder.Object;
	UStaticMesh* Cylinder = CylinderFinder.Object;
	BaseMaterial = MatFinder.Object;

	// Rigid body
	Body = CreateDefaultSubobject<UBoxComponent>(TEXT("Body"));
	Body->SetBoxExtent(FVector(225.f, 92.f, 36.f));
	Body->SetCollisionProfileName(UCollisionProfile::PhysicsActor_ProfileName);
	Body->SetSimulatePhysics(true);
	Body->SetLinearDamping(0.02f);
	Body->SetAngularDamping(0.4f);
	Body->BodyInstance.bUseCCD = true;
	Body->SetHiddenInGame(true);
	RootComponent = Body;

	// Visual body built from primitive shapes
	PaintParts.Add(MakePart(TEXT("Chassis"), Cube, Body, FVector(0, 0, -10), FVector(4.5f, 1.80f, 0.52f)));
	PaintParts.Add(MakePart(TEXT("Hood"), Cube, Body, FVector(150, 0, 19), FVector(1.3f, 1.72f, 0.08f), FRotator(-4, 0, 0)));
	PaintParts.Add(MakePart(TEXT("Roof"), Cube, Body, FVector(-35, 0, 58), FVector(1.7f, 1.5f, 0.06f)));
	PaintParts.Add(MakePart(TEXT("Spoiler"), Cube, Body, FVector(-212, 0, 46), FVector(0.32f, 1.76f, 0.04f)));
	GlassParts.Add(MakePart(TEXT("Cabin"), Cube, Body, FVector(-25, 0, 36), FVector(2.2f, 1.6f, 0.42f)));
	DarkParts.Add(MakePart(TEXT("SpoilerPostL"), Cube, Body, FVector(-208, -60, 30), FVector(0.12f, 0.06f, 0.30f)));
	DarkParts.Add(MakePart(TEXT("SpoilerPostR"), Cube, Body, FVector(-208, 60, 30), FVector(0.12f, 0.06f, 0.30f)));
	DarkParts.Add(MakePart(TEXT("Grille"), Cube, Body, FVector(224, 0, -14), FVector(0.05f, 0.9f, 0.16f)));
	DarkParts.Add(MakePart(TEXT("Diffuser"), Cube, Body, FVector(-222, 0, -28), FVector(0.1f, 1.5f, 0.12f)));
	HeadLights.Add(MakePart(TEXT("HeadL"), Cube, Body, FVector(224, -62, 2), FVector(0.06f, 0.38f, 0.12f)));
	HeadLights.Add(MakePart(TEXT("HeadR"), Cube, Body, FVector(224, 62, 2), FVector(0.06f, 0.38f, 0.12f)));
	TailLights.Add(MakePart(TEXT("TailL"), Cube, Body, FVector(-224, -62, 4), FVector(0.06f, 0.42f, 0.1f)));
	TailLights.Add(MakePart(TEXT("TailR"), Cube, Body, FVector(-224, 62, 4), FVector(0.06f, 0.42f, 0.1f)));

	// Wheels: FL, FR, RL, RR (index ^ 1 gives the opposite wheel on the same axle)
	const FVector Mounts[4] = { FVector(135, -84, -4), FVector(135, 84, -4), FVector(-130, -84, -4), FVector(-130, 84, -4) };
	const float Diameter = WheelRadius * 2.f; // m == scale of the 100 cm cylinder
	for (int32 i = 0; i < 4; ++i)
	{
		FCarWheel W;
		W.LocalMount = Mounts[i];
		W.bFront = i < 2;
		W.bDriven = !W.bFront;
		W.SuspensionLength = SuspensionRest;
		Wheels.Add(W);

		UStaticMeshComponent* Tire = MakePart(*FString::Printf(TEXT("Tire%d"), i), Cylinder, Body, Mounts[i], FVector(Diameter, Diameter, 0.26f), FRotator(0, 0, 90));
		TireParts.Add(Tire);
		// Rim and two spokes so wheel rotation is visible
		RimParts.Add(MakePart(*FString::Printf(TEXT("Rim%d"), i), Cylinder, Tire, FVector::ZeroVector, FVector(0.62f, 0.62f, 1.04f)));
		DarkParts.Add(MakePart(*FString::Printf(TEXT("SpokeA%d"), i), Cube, Tire, FVector::ZeroVector, FVector(0.58f / Diameter, 0.08f / Diameter, 1.08f)));
		DarkParts.Add(MakePart(*FString::Printf(TEXT("SpokeB%d"), i), Cube, Tire, FVector::ZeroVector, FVector(0.58f / Diameter, 0.08f / Diameter, 1.08f), FRotator(0, 90, 0)));
	}

	// Cameras
	SpringArm = CreateDefaultSubobject<USpringArmComponent>(TEXT("SpringArm"));
	SpringArm->SetupAttachment(Body);
	SpringArm->SetRelativeLocation(FVector(0, 0, 60));
	SpringArm->SetRelativeRotation(FRotator(-9, 0, 0));
	SpringArm->TargetArmLength = 650.f;
	SpringArm->SocketOffset = FVector(0, 0, 80);
	SpringArm->bDoCollisionTest = false;
	SpringArm->bInheritPitch = false;
	SpringArm->bInheritRoll = false;
	SpringArm->bInheritYaw = true;
	SpringArm->bEnableCameraLag = true;
	SpringArm->CameraLagSpeed = 12.f;
	SpringArm->bEnableCameraRotationLag = true;
	SpringArm->CameraRotationLagSpeed = 7.f;

	ChaseCamera = CreateDefaultSubobject<UCameraComponent>(TEXT("ChaseCamera"));
	ChaseCamera->SetupAttachment(SpringArm, USpringArmComponent::SocketName);
	ChaseCamera->SetFieldOfView(80.f);

	HoodCamera = CreateDefaultSubobject<UCameraComponent>(TEXT("HoodCamera"));
	HoodCamera->SetupAttachment(Body);
	HoodCamera->SetRelativeLocation(FVector(95, 0, 50));
	HoodCamera->SetFieldOfView(85.f);
	HoodCamera->SetAutoActivate(false);

	EngineAudio = CreateDefaultSubobject<UAudioComponent>(TEXT("EngineAudio"));
	EngineAudio->SetupAttachment(Body);
	EngineAudio->bAutoActivate = false;
}

UStaticMeshComponent* ARacingCar::MakePart(const TCHAR* Name, UStaticMesh* Mesh, USceneComponent* Parent, const FVector& Location, const FVector& Scale, const FRotator& Rotation)
{
	UStaticMeshComponent* Part = CreateDefaultSubobject<UStaticMeshComponent>(Name);
	Part->SetStaticMesh(Mesh);
	Part->SetupAttachment(Parent);
	Part->SetRelativeLocation(Location);
	Part->SetRelativeRotation(Rotation);
	Part->SetRelativeScale3D(Scale);
	Part->SetCollisionProfileName(UCollisionProfile::NoCollision_ProfileName);
	Part->SetGenerateOverlapEvents(false);
	Part->SetCanEverAffectNavigation(false);
	return Part;
}

void ARacingCar::BeginPlay()
{
	Super::BeginPlay();

	Body->SetMassOverrideInKg(NAME_None, MassKg, true);
	Body->SetCenterOfMass(FVector(5.f, 0.f, -22.f));

	auto Paint = [this](const TArray<TObjectPtr<UStaticMeshComponent>>& Parts, const FLinearColor& Color)
	{
		if (!BaseMaterial) { return; }
		UMaterialInstanceDynamic* MID = UMaterialInstanceDynamic::Create(BaseMaterial, this);
		MID->SetVectorParameterValue(TEXT("Color"), Color);
		for (UStaticMeshComponent* Part : Parts) { Part->SetMaterial(0, MID); }
	};
	Paint(PaintParts, BodyColor);
	Paint(GlassParts, FLinearColor(0.01f, 0.012f, 0.018f));
	Paint(DarkParts, FLinearColor(0.02f, 0.02f, 0.02f));
	Paint(HeadLights, FLinearColor(1.f, 0.95f, 0.85f));
	Paint(TailLights, FLinearColor(0.5f, 0.f, 0.f));
	Paint(TireParts, FLinearColor(0.015f, 0.015f, 0.015f));
	Paint(RimParts, FLinearColor(0.45f, 0.45f, 0.47f));

	EngineSound = NewObject<UEngineSoundWave>(this);
	EngineAudio->bOverrideAttenuation = true;
	EngineAudio->AttenuationOverrides.bAttenuate = true;
	EngineAudio->AttenuationOverrides.bSpatialize = true;
	EngineAudio->AttenuationOverrides.AttenuationShapeExtents = FVector(900.f, 0.f, 0.f);
	EngineAudio->AttenuationOverrides.FalloffDistance = 6000.f;
	EngineAudio->SetVolumeMultiplier(bAIDriver ? 0.6f : 1.f);
	EngineAudio->SetSound(EngineSound);
	EngineAudio->Play();
}

void ARacingCar::Tick(float DeltaSeconds)
{
	Super::Tick(DeltaSeconds);
	const float Dt = FMath::Clamp(DeltaSeconds, 0.0005f, 1.f / 30.f);

	if (!Body->RigidBodyIsAwake()) { Body->WakeRigidBody(); }
	ForwardSpeed = FVector::DotProduct(Body->GetPhysicsLinearVelocity(), GetActorForwardVector()) / 100.f;

	if (IsPlayerControlled()) { GatherPlayerInput(); }
	else if (bAIDriver) { UpdateAI(Dt); }

	UpdateGearSelection(Dt);
	UpdateSteering(Dt);
	UpdateGearbox(Dt);
	UpdateDrivetrain(Dt);
	SimulateWheels(Dt);
	ApplyAero();
	UpdateVisuals(Dt);
	UpdateRecovery(Dt);

	if (EngineSound) { EngineSound->SetParams(EngineRpm, ThrottleCmd, SkidAmount); }

	const float SpeedAlpha = FMath::Clamp(FMath::Abs(ForwardSpeed) / 80.f, 0.f, 1.f);
	ChaseCamera->SetFieldOfView(FMath::Lerp(78.f, 96.f, SpeedAlpha));
}

// ---------------------------------------------------------------- Input

void ARacingCar::GatherPlayerInput()
{
	APlayerController* PC = Cast<APlayerController>(GetController());
	if (!PC) { return; }

	float Throttle = 0.f, Brake = 0.f, Steer = 0.f;
	if (PC->IsInputKeyDown(EKeys::W) || PC->IsInputKeyDown(EKeys::Up)) { Throttle = 1.f; }
	if (PC->IsInputKeyDown(EKeys::S) || PC->IsInputKeyDown(EKeys::Down)) { Brake = 1.f; }
	if (PC->IsInputKeyDown(EKeys::A) || PC->IsInputKeyDown(EKeys::Left)) { Steer -= 1.f; }
	if (PC->IsInputKeyDown(EKeys::D) || PC->IsInputKeyDown(EKeys::Right)) { Steer += 1.f; }
	bool bHB = PC->IsInputKeyDown(EKeys::SpaceBar) || PC->IsInputKeyDown(EKeys::Gamepad_FaceButton_Bottom);

	// Gamepad (bonus)
	Throttle = FMath::Max(Throttle, PC->GetInputAnalogKeyState(EKeys::Gamepad_RightTriggerAxis));
	Brake = FMath::Max(Brake, PC->GetInputAnalogKeyState(EKeys::Gamepad_LeftTriggerAxis));
	const float PadSteer = PC->GetInputAnalogKeyState(EKeys::Gamepad_LeftX);
	if (FMath::Abs(PadSteer) > 0.15f && FMath::Abs(PadSteer) > FMath::Abs(Steer)) { Steer = PadSteer; }

	bool bCamera = PC->WasInputKeyJustPressed(EKeys::C) || PC->WasInputKeyJustPressed(EKeys::Gamepad_FaceButton_Top);
	bool bReset = PC->WasInputKeyJustPressed(EKeys::R) || PC->WasInputKeyJustPressed(EKeys::Gamepad_Special_Left);
	if (PC->WasInputKeyJustPressed(EKeys::T)) { bTCS = !bTCS; }

	// Mobile touch buttons
	if (const ARacingHUD* HUD = PC->GetHUD<ARacingHUD>())
	{
		if (HUD->IsButtonDown(ETouchButton::Throttle)) { Throttle = 1.f; }
		if (HUD->IsButtonDown(ETouchButton::Brake)) { Brake = 1.f; }
		if (HUD->IsButtonDown(ETouchButton::SteerLeft)) { Steer -= 1.f; }
		if (HUD->IsButtonDown(ETouchButton::SteerRight)) { Steer += 1.f; }
		bHB |= HUD->IsButtonDown(ETouchButton::Handbrake);
		bCamera |= HUD->WasButtonPressed(ETouchButton::Camera);
		bReset |= HUD->WasButtonPressed(ETouchButton::Reset);
	}

	RawThrottle = FMath::Clamp(Throttle, 0.f, 1.f);
	RawBrake = FMath::Clamp(Brake, 0.f, 1.f);
	RawSteer = FMath::Clamp(Steer, -1.f, 1.f);
	bHandbrake = bHB;

	if (bCamera) { ToggleCamera(); }
	if (bReset && !bInputLocked) { ResetToTrack(); }
}

void ARacingCar::UpdateAI(float Dt)
{
	if (!Track) { return; }

	const float Dist = Track->GetDistanceAtLocation(GetActorLocation());
	const float Speed = FMath::Max(ForwardSpeed, 0.f);

	// Steering: pure pursuit towards a look-ahead point on the racing line
	const float LookAhead = FMath::Clamp(Speed * 0.55f, 9.f, 40.f) * 100.f;
	const float TargetDist = Dist + LookAhead;
	const FVector Target = Track->GetLocationAtDistance(TargetDist) + Track->GetRightAtDistance(TargetDist) * AILaneOffset;
	const FVector Local = GetActorTransform().InverseTransformPosition(Target);
	const float AngleDeg = FMath::RadiansToDegrees(FMath::Atan2(Local.Y, Local.X));
	RawSteer = FMath::Clamp(AngleDeg / FMath::Max(CurrentMaxSteer(), 1.f), -1.f, 1.f);

	// Speed planning: corner speed from curvature, then braking distance
	const float LatAccel = 9.5f * AISkill;
	const float BrakeDecel = 8.f * AISkill;
	float Allowed = 90.f;
	for (float Ahead = 0.f; Ahead <= 200.f; Ahead += 10.f)
	{
		const float D = Dist + Ahead * 100.f;
		const float H1 = HeadingOf(Track->GetDirectionAtDistance(D - 1000.f));
		const float H2 = HeadingOf(Track->GetDirectionAtDistance(D + 1000.f));
		const float Curvature = FMath::Abs(FMath::FindDeltaAngleRadians(H1, H2)) / 20.f;
		const float CornerSpeed = Curvature > 1e-4f ? FMath::Sqrt(LatAccel / Curvature) : 90.f;
		const float Reachable = FMath::Sqrt(CornerSpeed * CornerSpeed + 2.f * BrakeDecel * FMath::Max(Ahead - 5.f, 0.f));
		Allowed = FMath::Min(Allowed, Reachable);
	}

	if (Speed < Allowed - 0.5f) { RawThrottle = 1.f - 0.3f * FMath::Abs(RawSteer); RawBrake = 0.f; }
	else if (Speed > Allowed + 1.5f) { RawThrottle = 0.f; RawBrake = FMath::Clamp((Speed - Allowed) / 6.f, 0.2f, 1.f); }
	else { RawThrottle = 0.35f; RawBrake = 0.f; }
	bHandbrake = false;

	// Stuck against a wall? Put it back on the track.
	if (!bInputLocked && Speed < 1.5f) { StuckTimer += Dt; } else { StuckTimer = 0.f; }
	if (StuckTimer > 3.f) { ResetToTrack(); }
}

// ---------------------------------------------------------------- Driving model

void ARacingCar::UpdateGearSelection(float Dt)
{
	if (bInputLocked)
	{
		ThrottleCmd = 0.f;
		BrakeCmd = 1.f;
		bHandbrake = false;
		CurrentGear = FMath::Max(CurrentGear, 1);
		return;
	}

	// Holding brake at a standstill engages reverse (like most racing games)
	if (CurrentGear >= 1)
	{
		if (RawBrake > 0.1f && RawThrottle < 0.1f && ForwardSpeed < 0.5f) { ReverseHoldTimer += Dt; }
		else { ReverseHoldTimer = 0.f; }
		if (ReverseHoldTimer > 0.35f) { CurrentGear = -1; ReverseHoldTimer = 0.f; }
	}
	else if (RawThrottle > 0.1f && ForwardSpeed > -0.5f)
	{
		CurrentGear = 1;
	}

	if (CurrentGear == -1) { ThrottleCmd = RawBrake; BrakeCmd = RawThrottle; }
	else { ThrottleCmd = RawThrottle; BrakeCmd = RawBrake; }
}

float ARacingCar::CurrentMaxSteer() const
{
	const float Alpha = FMath::Clamp(FMath::Abs(ForwardSpeed) / 45.f, 0.f, 1.f);
	return FMath::Lerp(MaxSteerAngle, HighSpeedSteerAngle, Alpha);
}

void ARacingCar::UpdateSteering(float Dt)
{
	const float Target = RawSteer * CurrentMaxSteer();
	SteerAngle = FMath::FInterpConstantTo(SteerAngle, Target, Dt, SteerSpeed);
}

void ARacingCar::UpdateGearbox(float Dt)
{
	if (ShiftTimer > 0.f) { ShiftTimer -= Dt; return; }
	if (CurrentGear < 1) { return; }

	const int32 NumGears = GearRatios.Num();
	if (WheelRpm > UpshiftRpm && CurrentGear < NumGears)
	{
		++CurrentGear;
		ShiftTimer = ShiftTime;
	}
	else if (CurrentGear > 1)
	{
		const float LowerGearRpm = WheelRpm * GearRatios[CurrentGear - 2] / GearRatios[CurrentGear - 1];
		if (WheelRpm < DownshiftRpm && LowerGearRpm < UpshiftRpm - 700.f)
		{
			--CurrentGear;
			ShiftTimer = ShiftTime * 0.6f;
		}
	}
}

float ARacingCar::EngineTorqueAt(float Rpm) const
{
	static const float Rpms[] = { 0.f, 1000.f, 2000.f, 3000.f, 4000.f, 5000.f, 6000.f, 7000.f, 7600.f, 8000.f };
	static const float Torques[] = { 200.f, 260.f, 340.f, 420.f, 480.f, 520.f, 515.f, 480.f, 430.f, 0.f };
	constexpr int32 Count = UE_ARRAY_COUNT(Rpms);
	if (Rpm <= Rpms[0]) { return Torques[0]; }
	for (int32 i = 1; i < Count; ++i)
	{
		if (Rpm <= Rpms[i])
		{
			const float A = (Rpm - Rpms[i - 1]) / (Rpms[i] - Rpms[i - 1]);
			return FMath::Lerp(Torques[i - 1], Torques[i], A);
		}
	}
	return 0.f;
}

void ARacingCar::UpdateDrivetrain(float Dt)
{
	float DrivenOmega = 0.f;
	int32 DrivenCount = 0;
	for (const FCarWheel& W : Wheels)
	{
		if (W.bDriven) { DrivenOmega += W.Omega; ++DrivenCount; }
	}
	DrivenCount = FMath::Max(DrivenCount, 1);
	DrivenOmega /= DrivenCount;

	const float Ratio = (CurrentGear == -1) ? -ReverseRatio : GearRatios[FMath::Clamp(CurrentGear, 1, GearRatios.Num()) - 1];
	const float TotalRatio = Ratio * FinalDrive;
	WheelRpm = FMath::Max(0.f, DrivenOmega * TotalRatio * 60.f / (2.f * UE_PI));

	// Clutch slip at launch keeps the engine in its torque band
	const float LaunchRpm = FMath::Lerp(IdleRpm, 3500.f, ThrottleCmd);
	const float TargetRpm = FMath::Clamp(FMath::Max(WheelRpm, LaunchRpm), IdleRpm, RedlineRpm + 300.f);
	EngineRpm = FMath::FInterpTo(EngineRpm, TargetRpm, Dt, 15.f);

	float EngineTorque = 0.f;
	const bool bLimiter = WheelRpm >= RedlineRpm;
	if (ThrottleCmd > 0.02f && !bLimiter)
	{
		EngineTorque = EngineTorqueAt(EngineRpm) * ThrottleCmd * TcsFactor;
	}
	else if (WheelRpm > IdleRpm)
	{
		EngineTorque = -(20.f + 60.f * WheelRpm / RedlineRpm); // engine braking
	}
	if (ShiftTimer > 0.f) { EngineTorque = 0.f; }

	DriveTorquePerWheel = EngineTorque * TotalRatio * DrivetrainEfficiency / DrivenCount;
}

void ARacingCar::SimulateWheels(float Dt)
{
	UWorld* World = GetWorld();
	const FTransform T = Body->GetComponentTransform();
	const FVector Up = T.GetUnitAxis(EAxis::Z);
	const FVector Fwd = T.GetUnitAxis(EAxis::X);
	const float MaxLenCm = (SuspensionRest + WheelRadius) * 100.f;

	FCollisionQueryParams Params(SCENE_QUERY_STAT(RacingCarWheel), false, this);

	// Pass 1: suspension ray casts
	for (FCarWheel& W : Wheels)
	{
		const FVector Mount = T.TransformPosition(W.LocalMount);
		FHitResult Hit;
		W.PrevCompression = W.Compression;
		if (World->LineTraceSingleByChannel(Hit, Mount, Mount - Up * MaxLenCm, ECC_Visibility, Params) && Hit.bBlockingHit)
		{
			W.bGrounded = true;
			W.RawCompression = SuspensionRest + WheelRadius - Hit.Distance / 100.f;
			W.Compression = FMath::Clamp(W.RawCompression, 0.f, SuspensionRest);
			W.ContactPoint = Hit.ImpactPoint;
			W.ContactNormal = Hit.ImpactNormal;
			const UPrimitiveComponent* HitComp = Hit.GetComponent();
			const bool bOffroad = HitComp && HitComp->ComponentHasTag(TEXT("Offroad"));
			W.SurfaceGrip = bOffroad ? 0.6f : 1.f;
			W.SurfaceDrag = bOffroad ? 0.06f : 0.f;
		}
		else
		{
			W.bGrounded = false;
			W.RawCompression = 0.f;
			W.Compression = 0.f;
		}
		if (bFirstPhysicsFrame) { W.PrevCompression = W.Compression; }
		W.SuspensionLength = SuspensionRest - W.Compression;
	}
	bFirstPhysicsFrame = false;

	// Pass 2: suspension + tyre forces
	float MaxSkid = 0.f;
	float DrivenSlipMax = 0.f;
	bool bAnyAbs = false;
	for (int32 i = 0; i < Wheels.Num(); ++i)
	{
		FCarWheel& W = Wheels[i];
		const FCarWheel& Opposite = Wheels[i ^ 1];
		const float DriveT = W.bDriven ? DriveTorquePerWheel : 0.f;
		const bool bWheelHandbrake = !W.bFront && bHandbrake;
		float BrakeT = BrakeCmd * (W.bFront ? BrakeTorqueFront : BrakeTorqueRear);
		if (bWheelHandbrake) { BrakeT += HandbrakeTorque; }

		if (!W.bGrounded)
		{
			W.Load = 0.f;
			W.SlipRatio = 0.f;
			W.SlipAngle = 0.f;
			W.Omega += DriveT / WheelInertia * Dt;
			ApplyBrakeTorque(W.Omega, BrakeT, Dt, WheelInertia);
			W.Omega = FMath::Clamp(W.Omega * FMath::Max(0.f, 1.f - 0.3f * Dt), -400.f, 400.f);
			continue;
		}

		// Suspension
		const float Spring = W.bFront ? SpringFront : SpringRear;
		const float AntiRoll = W.bFront ? AntiRollFront : AntiRollRear;
		const float CompVel = (W.Compression - W.PrevCompression) / Dt;
		float SuspForce = Spring * W.Compression
			+ (CompVel > 0.f ? DamperBump : DamperRebound) * CompVel
			+ AntiRoll * (W.Compression - Opposite.Compression);
		if (W.RawCompression > SuspensionRest)
		{
			SuspForce += BumpStopStiffness * (W.RawCompression - SuspensionRest);
		}
		SuspForce = FMath::Max(SuspForce, 0.f);
		W.Load = SuspForce;

		// Tyre frame on the contact patch
		const FVector N = W.ContactNormal;
		const FVector SteerFwd = W.bFront ? Fwd.RotateAngleAxis(SteerAngle, Up) : Fwd;
		const FVector TireFwd = (SteerFwd - N * FVector::DotProduct(SteerFwd, N)).GetSafeNormal();
		const FVector TireRight = FVector::CrossProduct(N, TireFwd);
		const FVector Vel = Body->GetPhysicsLinearVelocityAtPoint(W.ContactPoint) / 100.f;
		const float VLong = FVector::DotProduct(Vel, TireFwd);
		const float VLat = FVector::DotProduct(Vel, TireRight);
		const float PlanarSpeed = FMath::Sqrt(VLong * VLong + VLat * VLat);

		const float Fz = FMath::Min(SuspForce, MassKg * Gravity * 1.5f);
		const float FMax = Fz * TireGrip * W.SurfaceGrip;

		// Lateral: Pacejka at speed, blended into a static friction model near standstill
		const float SlipAngle = FMath::Atan2(VLat, FMath::Max(FMath::Abs(VLong), 0.5f));
		W.SlipAngle = SlipAngle;
		const float FyTire = -FMax * MagicFormula(SlipAngle, LatB, LatC, LatE);
		const float FyStatic = FMath::Clamp(-VLat * (Fz / Gravity) / Dt * 0.5f, -FMax, FMax);
		float Fy = FMath::Lerp(FyStatic, FyTire, FMath::Clamp((PlanarSpeed - 1.f) / 4.f, 0.f, 1.f));

		// Longitudinal: integrate wheel spin with enough sub-steps to stay stable
		const float Denom = FMath::Max(FMath::Abs(VLong), 4.f);
		const float Stiffness = FMax * LongB * LongC * WheelRadius * WheelRadius / Denom;
		const int32 Steps = FMath::Clamp(FMath::CeilToInt(Dt * Stiffness / WheelInertia * 1.5f), 2, 200);
		const float H = Dt / Steps;
		float FxSum = 0.f;
		float Slip = 0.f;
		for (int32 s = 0; s < Steps; ++s)
		{
			Slip = (W.Omega * WheelRadius - VLong) / Denom;
			const float FxStep = FMax * MagicFormula(Slip, LongB, LongC, LongE);
			W.Omega += (DriveT - FxStep * WheelRadius) / WheelInertia * H;
			float StepBrake = BrakeT;
			if (bABS && !bWheelHandbrake && BrakeCmd > 0.f && Slip < -AbsSlipThreshold && FMath::Abs(VLong) > 2.f)
			{
				StepBrake *= 0.3f;
				bAnyAbs = true;
			}
			ApplyBrakeTorque(W.Omega, StepBrake, H, WheelInertia);
			FxSum += FxStep;
		}
		float Fx = FxSum / Steps;
		W.SlipRatio = Slip;

		// Rolling resistance + gravel/grass drag
		Fx -= FMath::Clamp(VLong * 2.f, -1.f, 1.f) * Fz * (RollingResistance + W.SurfaceDrag);

		// Friction ellipse (combined slip)
		const float FTotal = FMath::Sqrt(Fx * Fx + Fy * Fy);
		if (FTotal > FMax && FTotal > UE_KINDA_SMALL_NUMBER)
		{
			const float Scale = FMax / FTotal;
			Fx *= Scale;
			Fy *= Scale;
		}

		const FVector Force = Up * SuspForce + TireFwd * Fx + TireRight * Fy; // Newtons
		Body->AddForceAtLocation(Force * 100.f, W.ContactPoint);              // UE uses kg*cm/s^2

		if (W.bDriven) { DrivenSlipMax = FMath::Max(DrivenSlipMax, Slip); }
		if (PlanarSpeed > 3.f)
		{
			const float LatSkid = FMath::Clamp((FMath::Abs(SlipAngle) - 0.14f) / 0.25f, 0.f, 1.f);
			const float LongSkid = FMath::Clamp((FMath::Abs(Slip) - 0.2f) / 0.4f, 0.f, 1.f);
			MaxSkid = FMath::Max(MaxSkid, FMath::Max(LatSkid, LongSkid));
		}
	}
	SkidAmount = MaxSkid;
	bAbsActive = bAnyAbs;

	// Traction control
	if (bTCS && ThrottleCmd > 0.1f && DrivenSlipMax > 0.16f) { TcsFactor = FMath::Max(0.15f, TcsFactor - 6.f * Dt); }
	else { TcsFactor = FMath::Min(1.f, TcsFactor + 2.5f * Dt); }
	if (!bTCS) { TcsFactor = 1.f; }
	bTcsActive = TcsFactor < 0.95f;
}

void ARacingCar::ApplyAero()
{
	const FVector V = Body->GetPhysicsLinearVelocity() / 100.f;
	const float Speed = V.Size();
	const FVector Drag = -V * Speed * 0.5f * AirDensity * DragArea;
	const float Downforce = 0.5f * AirDensity * LiftArea * ForwardSpeed * ForwardSpeed;
	Body->AddForce((Drag - GetActorUpVector() * Downforce) * 100.f);
}

// ---------------------------------------------------------------- Visuals / recovery

void ARacingCar::UpdateVisuals(float Dt)
{
	for (int32 i = 0; i < Wheels.Num(); ++i)
	{
		FCarWheel& W = Wheels[i];
		W.SpinAngle = FMath::Fmod(W.SpinAngle + W.Omega * Dt, 2.f * UE_PI);
		const float Steer = W.bFront ? FMath::DegreesToRadians(SteerAngle) : 0.f;
		const FQuat Rot = FQuat(FVector::UpVector, Steer) * FQuat(FVector::RightVector, W.SpinAngle) * FQuat(FVector::ForwardVector, UE_HALF_PI);
		TireParts[i]->SetRelativeLocationAndRotation(W.LocalMount - FVector(0, 0, W.SuspensionLength * 100.f), Rot);
	}

	// Brighter brake lights while braking
	const bool bBraking = BrakeCmd > 0.05f && !bInputLocked;
	for (UStaticMeshComponent* Light : TailLights)
	{
		if (UMaterialInstanceDynamic* MID = Cast<UMaterialInstanceDynamic>(Light->GetMaterial(0)))
		{
			MID->SetVectorParameterValue(TEXT("Color"), bBraking ? FLinearColor(1.f, 0.02f, 0.02f) : FLinearColor(0.35f, 0.f, 0.f));
		}
	}
}

void ARacingCar::UpdateRecovery(float Dt)
{
	// Upside down or on its side for a while -> reset
	if (GetActorUpVector().Z < 0.3f) { FlipTimer += Dt; } else { FlipTimer = 0.f; }
	if (FlipTimer > 2.5f) { ResetToTrack(); }
}

void ARacingCar::PlaceCar(const FTransform& Transform)
{
	SetActorTransform(Transform, false, nullptr, ETeleportType::TeleportPhysics);
	Body->SetPhysicsLinearVelocity(FVector::ZeroVector);
	Body->SetPhysicsAngularVelocityInDegrees(FVector::ZeroVector);
	for (FCarWheel& W : Wheels)
	{
		W.Omega = 0.f;
		W.Compression = 0.f;
		W.PrevCompression = 0.f;
	}
	bFirstPhysicsFrame = true;
	SteerAngle = 0.f;
	CurrentGear = 1;
	ShiftTimer = 0.f;
	EngineRpm = IdleRpm;
	StuckTimer = 0.f;
	FlipTimer = 0.f;
}

void ARacingCar::ResetToTrack()
{
	if (!Track) { return; }
	const float D = Track->GetDistanceAtLocation(GetActorLocation());
	FVector Loc = Track->GetLocationAtDistance(D) + Track->GetRightAtDistance(D) * (bAIDriver ? AILaneOffset : 0.f);
	Loc.Z += 90.f;
	PlaceCar(FTransform(Track->GetDirectionAtDistance(D).Rotation(), Loc));
}

void ARacingCar::ToggleCamera()
{
	bHoodCam = !bHoodCam;
	ChaseCamera->SetActive(!bHoodCam);
	HoodCamera->SetActive(bHoodCam);
}
