#include "RaceTrack.h"
#include "Components/SplineComponent.h"
#include "Components/InstancedStaticMeshComponent.h"
#include "ProceduralMeshComponent.h"
#include "Engine/StaticMesh.h"
#include "Engine/CollisionProfile.h"
#include "Materials/MaterialInstanceDynamic.h"
#include "UObject/ConstructorHelpers.h"

namespace
{
	/** Double-sided quad builder. Both windings share the given normal so the visible side is always lit correctly. */
	struct FMeshData
	{
		TArray<FVector> Vertices;
		TArray<int32> Triangles;
		TArray<FVector> Normals;
		TArray<FVector2D> UVs;

		void AddQuad(const FVector& A, const FVector& B, const FVector& C, const FVector& D, const FVector& Normal)
		{
			for (int32 Side = 0; Side < 2; ++Side)
			{
				const int32 Base = Vertices.Num();
				Vertices.Add(A); Vertices.Add(B); Vertices.Add(C); Vertices.Add(D);
				for (int32 k = 0; k < 4; ++k) { Normals.Add(Normal); }
				UVs.Add(FVector2D(0, 0)); UVs.Add(FVector2D(1, 0)); UVs.Add(FVector2D(1, 1)); UVs.Add(FVector2D(0, 1));
				if (Side == 0)
				{
					Triangles.Append({ Base, Base + 1, Base + 2, Base, Base + 2, Base + 3 });
				}
				else
				{
					Triangles.Append({ Base, Base + 2, Base + 1, Base, Base + 3, Base + 2 });
				}
			}
		}

		void Commit(UProceduralMeshComponent* Mesh, int32 Section, bool bCollision, UMaterialInterface* Material) const
		{
			if (Vertices.Num() == 0) { return; }
			Mesh->CreateMeshSection(Section, Vertices, Triangles, Normals, UVs, TArray<FColor>(), TArray<FProcMeshTangent>(), bCollision);
			Mesh->SetMaterial(Section, Material);
		}
	};

	// Circuit layout in metres (x forward, y right). Start/finish straight is along +X at the origin.
	const FVector2D CircuitPoints[] =
	{
		{ 0, 0 }, { 300, 0 }, { 420, 40 }, { 470, 150 }, { 430, 260 }, { 330, 300 }, { 250, 380 },
		{ 260, 500 }, { 360, 560 }, { 480, 540 }, { 560, 600 }, { 560, 720 }, { 450, 780 }, { 250, 760 },
		{ 80, 700 }, { -60, 600 }, { -120, 450 }, { -80, 300 }, { -150, 180 }, { -140, 60 }
	};
}

ARaceTrack::ARaceTrack()
{
	PrimaryActorTick.bCanEverTick = false;

	static ConstructorHelpers::FObjectFinder<UMaterialInterface> MatFinder(TEXT("/Engine/BasicShapes/BasicShapeMaterial.BasicShapeMaterial"));
	static ConstructorHelpers::FObjectFinder<UStaticMesh> CubeFinder(TEXT("/Engine/BasicShapes/Cube.Cube"));
	static ConstructorHelpers::FObjectFinder<UStaticMesh> CylinderFinder(TEXT("/Engine/BasicShapes/Cylinder.Cylinder"));
	static ConstructorHelpers::FObjectFinder<UStaticMesh> ConeFinder(TEXT("/Engine/BasicShapes/Cone.Cone"));
	BaseMaterial = MatFinder.Object;

	Root = CreateDefaultSubobject<USceneComponent>(TEXT("Root"));
	RootComponent = Root;

	Spline = CreateDefaultSubobject<USplineComponent>(TEXT("RacingLine"));
	Spline->SetupAttachment(Root);

	auto MakeProc = [this](const TCHAR* Name, bool bOffroad)
	{
		UProceduralMeshComponent* Mesh = CreateDefaultSubobject<UProceduralMeshComponent>(Name);
		Mesh->SetupAttachment(Root);
		Mesh->bUseAsyncCooking = false;
		Mesh->SetCollisionProfileName(UCollisionProfile::BlockAll_ProfileName);
		if (bOffroad) { Mesh->ComponentTags.Add(TEXT("Offroad")); }
		return Mesh;
	};
	RoadMesh = MakeProc(TEXT("Road"), false);
	CurbMesh = MakeProc(TEXT("Curbs"), false);
	RunoffMesh = MakeProc(TEXT("Runoff"), true);
	WallMesh = MakeProc(TEXT("Walls"), false);
	GroundMesh = MakeProc(TEXT("Ground"), true);

	auto MakeISM = [this](const TCHAR* Name, UStaticMesh* Mesh)
	{
		UInstancedStaticMeshComponent* ISM = CreateDefaultSubobject<UInstancedStaticMeshComponent>(Name);
		ISM->SetupAttachment(Root);
		ISM->SetStaticMesh(Mesh);
		ISM->SetCollisionEnabled(ECollisionEnabled::NoCollision);
		ISM->SetCanEverAffectNavigation(false);
		return ISM;
	};
	TreeTrunks = MakeISM(TEXT("TreeTrunks"), CylinderFinder.Object);
	TreeLeaves = MakeISM(TEXT("TreeLeaves"), ConeFinder.Object);
	Props = MakeISM(TEXT("Props"), CubeFinder.Object);
}

void ARaceTrack::BeginPlay()
{
	Super::BeginPlay();
	BuildTrack();
}

UMaterialInstanceDynamic* ARaceTrack::MakeMaterial(const FLinearColor& Color)
{
	UMaterialInstanceDynamic* MID = UMaterialInstanceDynamic::Create(BaseMaterial, this);
	if (MID) { MID->SetVectorParameterValue(TEXT("Color"), Color); }
	return MID;
}

void ARaceTrack::BuildTrack()
{
	if (bBuilt) { return; }
	bBuilt = true;

	Spline->ClearSplinePoints(false);
	FBox Bounds(ForceInit);
	for (const FVector2D& P : CircuitPoints)
	{
		const FVector Point(P.X * 100.f, P.Y * 100.f, 0.f);
		Spline->AddSplinePoint(Point, ESplineCoordinateSpace::Local, false);
		Bounds += Point;
	}
	Spline->SetClosedLoop(true, false);
	Spline->UpdateSpline();

	const float Length = Spline->GetSplineLength();
	const int32 N = FMath::Max(64, FMath::CeilToInt(Length / 300.f)); // a slice every ~3 m
	const float Step = Length / N;

	TArray<FVector> Centre, Right;
	Centre.SetNum(N + 1);
	Right.SetNum(N + 1);
	for (int32 i = 0; i <= N; ++i)
	{
		const float D = (i == N) ? 0.f : i * Step;
		FVector C = Spline->GetLocationAtDistanceAlongSpline(D, ESplineCoordinateSpace::Local);
		C.Z = 0.f;
		FVector R = Spline->GetRightVectorAtDistanceAlongSpline(D, ESplineCoordinateSpace::Local);
		R.Z = 0.f;
		Centre[i] = C;
		Right[i] = R.GetSafeNormal();
	}
	auto P = [&](int32 i, float Offset, float Z) { return Centre[i] + Right[i] * Offset + FVector(0, 0, Z); };

	const float Half = RoadWidth * 50.f;
	const FVector Up = FVector::UpVector;
	FMeshData Asphalt, Lines, CurbRed, CurbWhite, Runoff, WallWhite, WallRed, Ground;

	for (int32 i = 0; i < N; ++i)
	{
		Asphalt.AddQuad(P(i, -Half, 5), P(i, Half, 5), P(i + 1, Half, 5), P(i + 1, -Half, 5), Up);

		if ((i / 4) % 2 == 0)
		{
			Lines.AddQuad(P(i, -12, 6), P(i, 12, 6), P(i + 1, 12, 6), P(i + 1, -12, 6), Up);
		}

		for (const float S : { -1.f, 1.f })
		{
			const float LineIn = S * (Half - 60.f), LineOut = S * (Half - 35.f);
			Lines.AddQuad(P(i, LineIn, 6), P(i, LineOut, 6), P(i + 1, LineOut, 6), P(i + 1, LineIn, 6), Up);

			FMeshData& Curb = ((i / 2) % 2 == 0) ? CurbRed : CurbWhite;
			const float CurbIn = S * Half, CurbOut = S * (Half + 150.f);
			Curb.AddQuad(P(i, CurbIn, 7), P(i, CurbOut, 7), P(i + 1, CurbOut, 7), P(i + 1, CurbIn, 7), Up);

			const float RunIn = CurbOut, RunOut = S * (Half + WallOffset);
			Runoff.AddQuad(P(i, RunIn, 3), P(i, RunOut, 3), P(i + 1, RunOut, 3), P(i + 1, RunIn, 3), Up);

			FMeshData& Wall = ((i / 4) % 2 == 0) ? WallWhite : WallRed;
			const FVector Inward = -Right[i] * S;
			Wall.AddQuad(P(i, RunOut, 0), P(i + 1, RunOut, 0), P(i + 1, RunOut, WallHeight), P(i, RunOut, WallHeight), Inward);
		}
	}

	// Chequered start/finish line
	{
		const FVector Dir = Spline->GetDirectionAtDistanceAlongSpline(0.f, ESplineCoordinateSpace::Local).GetSafeNormal2D();
		const int32 Cols = 14;
		const float CellW = 2.f * Half / Cols;
		const float CellH = 60.f;
		for (int32 Row = 0; Row < 2; ++Row)
		{
			for (int32 Col = 0; Col < Cols; ++Col)
			{
				if ((Row + Col) % 2 != 0) { continue; }
				const FVector Origin = Centre[0] + Right[0] * (-Half + Col * CellW) + Dir * (Row * CellH) + FVector(0, 0, 6.5f);
				Lines.AddQuad(Origin, Origin + Right[0] * CellW, Origin + Right[0] * CellW + Dir * CellH, Origin + Dir * CellH, Up);
			}
		}
	}

	// Ground: 8 km square of grass
	{
		const FVector C = Bounds.GetCenter();
		const float E = 400000.f;
		Ground.AddQuad(FVector(C.X - E, C.Y - E, 0), FVector(C.X + E, C.Y - E, 0), FVector(C.X + E, C.Y + E, 0), FVector(C.X - E, C.Y + E, 0), Up);
	}

	Asphalt.Commit(RoadMesh, 0, true, MakeMaterial(FLinearColor(0.035f, 0.035f, 0.04f)));
	Lines.Commit(RoadMesh, 1, false, MakeMaterial(FLinearColor(0.85f, 0.85f, 0.85f)));
	CurbRed.Commit(CurbMesh, 0, true, MakeMaterial(FLinearColor(0.6f, 0.02f, 0.02f)));
	CurbWhite.Commit(CurbMesh, 1, true, MakeMaterial(FLinearColor(0.85f, 0.85f, 0.85f)));
	Runoff.Commit(RunoffMesh, 0, true, MakeMaterial(FLinearColor(0.32f, 0.27f, 0.19f)));
	WallWhite.Commit(WallMesh, 0, true, MakeMaterial(FLinearColor(0.8f, 0.8f, 0.8f)));
	WallRed.Commit(WallMesh, 1, true, MakeMaterial(FLinearColor(0.55f, 0.04f, 0.04f)));
	Ground.Commit(GroundMesh, 0, true, MakeMaterial(FLinearColor(0.06f, 0.18f, 0.04f)));

	BuildScenery(Bounds);
}

void ARaceTrack::BuildScenery(const FBox& Bounds)
{
	TreeTrunks->SetMaterial(0, MakeMaterial(FLinearColor(0.12f, 0.07f, 0.03f)));
	TreeLeaves->SetMaterial(0, MakeMaterial(FLinearColor(0.03f, 0.12f, 0.03f)));
	Props->SetMaterial(0, MakeMaterial(FLinearColor(0.35f, 0.36f, 0.38f)));

	const float Half = RoadWidth * 50.f;
	const float Clearance = Half + WallOffset + 800.f;

	FRandomStream Rand(1337);
	const FBox Area = Bounds.ExpandBy(FVector(15000.f, 15000.f, 0.f));
	for (int32 k = 0; k < 600; ++k)
	{
		const FVector Pt(Rand.FRandRange(Area.Min.X, Area.Max.X), Rand.FRandRange(Area.Min.Y, Area.Max.Y), 0.f);
		const FVector Closest = Spline->FindLocationClosestToWorldLocation(GetActorTransform().TransformPosition(Pt), ESplineCoordinateSpace::Local);
		if (FVector::Dist2D(Pt, Closest) < Clearance) { continue; }
		const float S = Rand.FRandRange(0.8f, 1.5f);
		TreeTrunks->AddInstance(FTransform(FRotator::ZeroRotator, Pt + FVector(0, 0, 200.f * S), FVector(0.45f * S, 0.45f * S, 4.f * S)));
		TreeLeaves->AddInstance(FTransform(FRotator(0, Rand.FRandRange(0.f, 360.f), 0), Pt + FVector(0, 0, 750.f * S), FVector(3.5f * S, 3.5f * S, 7.f * S)));
	}

	// Grandstands on the left of the main straight
	for (float D = 3000.f; D <= 15000.f; D += 3000.f)
	{
		const FVector C = GetLocationAtDistance(D);
		const FVector Dir = GetDirectionAtDistance(D);
		const FVector R = GetRightAtDistance(D);
		const FRotator Rot(0.f, Dir.Rotation().Yaw, 0.f);
		for (int32 Tier = 0; Tier < 4; ++Tier)
		{
			const float Out = Half + WallOffset + 700.f + Tier * 350.f;
			const float H = 150.f + Tier * 220.f;
			Props->AddInstance(FTransform(Rot, C - R * Out + FVector(0, 0, H * 0.5f), FVector(26.f, 3.5f, H / 100.f)));
		}
	}

	// Start gantry
	{
		const FVector C = GetLocationAtDistance(0.f);
		const FVector R = GetRightAtDistance(0.f);
		const FRotator Rot(0.f, GetDirectionAtDistance(0.f).Rotation().Yaw, 0.f);
		const float Span = Half + 400.f;
		Props->AddInstance(FTransform(Rot, C + R * Span + FVector(0, 0, 350.f), FVector(0.6f, 0.6f, 7.f)));
		Props->AddInstance(FTransform(Rot, C - R * Span + FVector(0, 0, 350.f), FVector(0.6f, 0.6f, 7.f)));
		Props->AddInstance(FTransform(Rot, C + FVector(0, 0, 680.f), FVector(1.2f, 2.f * Span / 100.f + 0.6f, 1.2f)));
	}
}

float ARaceTrack::GetLength() const
{
	return Spline->GetSplineLength();
}

float ARaceTrack::WrapDistance(float Distance) const
{
	const float L = GetLength();
	if (L <= 0.f) { return 0.f; }
	float D = FMath::Fmod(Distance, L);
	if (D < 0.f) { D += L; }
	return D;
}

FVector ARaceTrack::GetLocationAtDistance(float Distance) const
{
	return Spline->GetLocationAtDistanceAlongSpline(WrapDistance(Distance), ESplineCoordinateSpace::World);
}

FVector ARaceTrack::GetDirectionAtDistance(float Distance) const
{
	FVector D = Spline->GetDirectionAtDistanceAlongSpline(WrapDistance(Distance), ESplineCoordinateSpace::World);
	D.Z = 0.f;
	return D.GetSafeNormal();
}

FVector ARaceTrack::GetRightAtDistance(float Distance) const
{
	FVector R = Spline->GetRightVectorAtDistanceAlongSpline(WrapDistance(Distance), ESplineCoordinateSpace::World);
	R.Z = 0.f;
	return R.GetSafeNormal();
}

float ARaceTrack::GetDistanceAtLocation(const FVector& WorldLocation) const
{
	const float Key = Spline->FindInputKeyClosestToWorldLocation(WorldLocation);
	return WrapDistance(Spline->GetDistanceAlongSplineAtSplineInputKey(Key));
}

FTransform ARaceTrack::GetGridTransform(int32 Slot) const
{
	const int32 Row = Slot / 2;
	const int32 Col = Slot % 2;
	const float D = WrapDistance(GetLength() - 1200.f - Row * 1000.f - Col * 450.f);
	FVector Loc = GetLocationAtDistance(D) + GetRightAtDistance(D) * (Col == 0 ? -320.f : 320.f);
	Loc.Z = 75.f;
	return FTransform(GetDirectionAtDistance(D).Rotation(), Loc);
}
